package com.sap.cap.sflight.processor;

import cds.gen.travelservice.Booking;
import cds.gen.travelservice.Booking_;
import cds.gen.travelservice.Flight;
import cds.gen.travelservice.Flight_;
import cds.gen.travelservice.Travel;
import cds.gen.travelservice.TravelService_;
import cds.gen.travelservice.Travel_;
import com.sap.cds.CdsDiffProcessor;
import com.sap.cds.CdsDiffProcessor.DiffVisitor;
import com.sap.cds.impl.diff.DiffProcessor;
import com.sap.cds.ql.CQL;
import com.sap.cds.ql.Select;
import com.sap.cds.ql.Update;
import com.sap.cds.ql.cqn.CqnAnalyzer;
import com.sap.cds.ql.cqn.CqnDelete;
import com.sap.cds.ql.cqn.CqnUpdate;
import com.sap.cds.ql.cqn.Path;
import com.sap.cds.reflect.CdsAssociationType;
import com.sap.cds.reflect.CdsElement;
import com.sap.cds.reflect.CdsStructuredType;
import com.sap.cds.services.ErrorStatuses;
import com.sap.cds.services.EventContext;
import com.sap.cds.services.ServiceException;
import com.sap.cds.services.cds.CdsDeleteEventContext;
import com.sap.cds.services.cds.CqnService;
import com.sap.cds.services.handler.EventHandler;
import com.sap.cds.services.handler.annotations.Before;
import com.sap.cds.services.handler.annotations.ServiceName;
import com.sap.cds.services.persistence.PersistenceService;
import com.sap.cds.services.utils.StringUtils;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cds.gen.travelservice.TravelService_.FLIGHT;

@Component
@ServiceName(TravelService_.CDS_NAME)
public class UpdateFlightSeatsHandler implements EventHandler {

    public static final String TO_BOOKING = "to_Booking";
    public static final String CONNECTION_ID = "ConnectionID";
    static final String MSG_SEATS_UNAVAILABLE = "error.flight.seats.unavailable";
    static final String MSG_FLIGHT_KEY_INCOMPLETE = "error.booking.flight.incomplete";

    private final PersistenceService persistenceService;

    public UpdateFlightSeatsHandler(PersistenceService persistenceService) {
        this.persistenceService = persistenceService;
    }

    enum Status {
        ADDED,
        DELETED
    }

    @Before(event = { "CREATE", "UPDATE", "DELETE" }, entity = Travel_.CDS_NAME)
    public void updateSeatsDiffProc(EventContext context, List<Travel> travels) {

        Map<Status, List<Booking>> modifications = new EnumMap<>(Status.class);

        switch (context.getEvent()) {

            case CqnService.EVENT_CREATE:
                modifications.putIfAbsent(Status.ADDED, new ArrayList<>());
                for (Travel travel : travels) {
                    modifications.get(Status.ADDED).addAll(travel.toBooking());
                }
                break;

            case CqnService.EVENT_DELETE:
                modifications.putIfAbsent(Status.DELETED, new ArrayList<>());
                modifications.get(Status.DELETED)
                        .addAll(getOldStateTravel(getTravelUuidFromDeleteCqn(context)).toBooking());
                break;

            case CqnService.EVENT_UPDATE:
                for (Travel travel : travels) {
                    handleUpdatedTravelWithDiffProcessor(context, travel, modifications);
                }
                break;

            default:
                throw new IllegalStateException("Unexpected value: " + context.getEvent());

        }

        updateSeatsOnFlights(getFlights(modifications));

    }

    private void handleUpdatedTravelWithDiffProcessor(EventContext context, Travel newState,
            Map<Status, List<Booking>> modifications) {


        if(StringUtils.isEmpty(newState.travelUUID())) {
            // this update does not even have a TravelUUID. No reason to continue.
            return;
        }

        CdsDiffProcessor diffProcessor = DiffProcessor.create();
        Travel oldState = getOldStateTravel(newState.travelUUID());
        diffProcessor.add(
                (path, cdsElement, cdsType) -> {
                    if (cdsElement != null) {
                        if (path.target().type().getQualifiedName().equals(Travel_.CDS_NAME)
                                && cdsElement.getName().equals(TO_BOOKING)) {
                            return true;
                        } else {
                            return path.target().type().getQualifiedName().equals(Flight_.CDS_NAME)
                                && cdsElement.getName().equals(CONNECTION_ID);
                        }
                    } else {
                        return false;
                    }
                },
                new BookingDiffVisitor(modifications, newState, oldState));

        diffProcessor.process(newState, oldState, context.getTarget());
    }

    private Travel getOldStateTravel(String travelUUID) {
        Select<Travel_> query = Select.from(TravelService_.TRAVEL)
                .where(t -> t.TravelUUID().eq(travelUUID).and(t.IsActiveEntity().eq(true)))
                .columns(Travel_::TravelUUID, t -> t.to_Booking()
                        .expand(Booking_::BookingUUID, Booking_::to_Carrier_AirlineID, Booking_::FlightDate,
                                Booking_::ConnectionID, b -> b.to_Flight()
                                        .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID,
                                                Flight_::OccupiedSeats)));
        return this.persistenceService.run(query).single(Travel.class);
    }

    private String getTravelUuidFromDeleteCqn(EventContext context) {
        CqnAnalyzer cqnAnalyzer = CqnAnalyzer.create(context.getModel());
        CqnDelete deleteStatement = ((CdsDeleteEventContext) context).getCqn();
        return (String) cqnAnalyzer.analyze(deleteStatement).targetKeyValues().get("TravelUUID");
    }

    void updateSeatsOnFlights(Map<Status, List<Flight>> flightsStatus) {

        Map<FlightKey, Integer> seatDeltas = new LinkedHashMap<>();
        flightsStatus.forEach((status, flights) -> {
            int delta = status == Status.ADDED ? 1 : -1;
            flights.forEach(f -> seatDeltas.merge(new FlightKey(f.airlineID(), f.flightDate(), f.connectionID()),
                    delta, Integer::sum));
        });

        seatDeltas.forEach((key, delta) -> {
            if (delta == 0) {
                return;
            }
            CqnUpdate updateSeats = Update.entity(FLIGHT)
                    .where(f -> f.AirlineID().eq(key.airlineID())
                            .and(f.FlightDate().eq(key.flightDate()))
                            .and(f.ConnectionID().eq(key.connectionID()))
                            .and(delta > 0
                                    ? f.MaximumSeats().minus(f.OccupiedSeats()).ge(delta)
                                    : f.OccupiedSeats().ge(-delta)))
                    .set(Flight.OCCUPIED_SEATS, CQL.get(Flight.OCCUPIED_SEATS).plus(delta));
            if (this.persistenceService.run(updateSeats).rowCount() == 0) {
                throw new ServiceException(ErrorStatuses.CONFLICT, MSG_SEATS_UNAVAILABLE, key.airlineID(),
                        key.connectionID(), key.flightDate());
            }
        });
    }

    Map<Status, List<Flight>> getFlights(Map<Status, List<Booking>> bookings) {

        Map<Status, List<Flight>> flightsFromBookings = new EnumMap<>(Status.class);
        bookings.forEach((status, bookingList) -> {
            List<Flight> flights = bookingList.stream().map(UpdateFlightSeatsHandler::flightOf).toList();
            if (!flights.isEmpty()) {
                flightsFromBookings.put(status, flights);
            }
        });
        return flightsFromBookings;
    }

    private static Flight flightOf(Booking booking) {
        Flight flight = Flight.create();
        Flight bookedFlight = booking.toFlight() != null ? booking.toFlight() : Flight.create();
        flight.airlineID(bookedFlight.airlineID() != null ? bookedFlight.airlineID() : booking.toCarrierAirlineID());
        flight.flightDate(bookedFlight.flightDate() != null ? bookedFlight.flightDate() : booking.flightDate());
        flight.connectionID(
                bookedFlight.connectionID() != null ? bookedFlight.connectionID() : booking.connectionID());
        if (flight.airlineID() == null || flight.flightDate() == null || flight.connectionID() == null) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, MSG_FLIGHT_KEY_INCOMPLETE, booking.bookingUUID());
        }
        return flight;
    }

    private record FlightKey(String airlineID, LocalDate flightDate, String connectionID) {
    }

    private static class BookingDiffVisitor implements DiffVisitor {
        private final Map<Status, List<Booking>> modifications;
        private final Travel newState;
        private final Travel oldState;

        public BookingDiffVisitor(Map<Status, List<Booking>> modifications, Travel newState, Travel oldState) {
            this.modifications = modifications;
            this.newState = newState;
            this.oldState = oldState;
        }

        @Override
        public void changed(Path newPath, Path oldPath, CdsElement element, Object newValue, Object oldValue) {

            if (newPath.target().type().getQualifiedName().equals(Flight_.CDS_NAME)
                    && element.getName().equals(CONNECTION_ID)) {

                modifications.putIfAbsent(Status.ADDED, new ArrayList<>());
                modifications.putIfAbsent(Status.DELETED, new ArrayList<>());

                List<Booking> newBooking = newState.toBooking();
                List<Booking> oldBooking = oldState.toBooking();
                modifications.get(Status.ADDED).addAll(newBooking);
                modifications.get(Status.DELETED).addAll(oldBooking);

            }
        }

        @Override
        public void added(Path newPath, Path oldPath, CdsElement association, Map<String, Object> newValue) {
            CdsStructuredType target = association != null ? association.getType().as(CdsAssociationType.class).getTarget() : newPath.target().type();

            if (target.getQualifiedName().equals(Booking_.CDS_NAME)
                    || Objects.requireNonNull(association).getName().equals(TO_BOOKING)) {
                modifications.putIfAbsent(Status.ADDED, new ArrayList<>());
                Booking addedBooking = Booking.create();
                addedBooking.putAll(newValue);
                modifications.get(Status.ADDED).add(addedBooking);
            }
        }

        @Override
        public void removed(Path newPath, Path oldPath, CdsElement association, Map<String, Object> oldValue) {
            CdsStructuredType target = association != null ? association.getType().as(CdsAssociationType.class).getTarget() : newPath.target().type();
            if (target.getQualifiedName().equals(Booking_.CDS_NAME)
                    || Objects.requireNonNull(association).getName().equals(TO_BOOKING)) {
                modifications.putIfAbsent(Status.DELETED, new ArrayList<>());
                Booking addedBooking = Booking.create();
                addedBooking.putAll(oldValue);
                modifications.get(Status.DELETED).add(addedBooking);
            }
        }
    }
}
