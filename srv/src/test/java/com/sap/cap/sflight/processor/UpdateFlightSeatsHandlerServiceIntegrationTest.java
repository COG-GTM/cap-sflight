package com.sap.cap.sflight.processor;

import static cds.gen.travelservice.TravelService_.BOOKING;
import static cds.gen.travelservice.TravelService_.FLIGHT;
import static cds.gen.travelservice.TravelService_.TRAVEL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.test.context.support.WithMockUser;

import com.sap.cds.ql.Delete;
import com.sap.cds.ql.Select;
import com.sap.cds.ql.Update;
import com.sap.cds.ql.cqn.CqnSelect;
import com.sap.cds.ql.cqn.CqnUpdate;
import com.sap.cds.services.ErrorStatuses;
import com.sap.cds.services.ServiceException;
import com.sap.cds.services.persistence.PersistenceService;

import cds.gen.travelservice.Booking;
import cds.gen.travelservice.Booking_;
import cds.gen.travelservice.Flight;
import cds.gen.travelservice.Flight_;
import cds.gen.travelservice.Travel;
import cds.gen.travelservice.TravelService;
import cds.gen.travelservice.Travel_;

@SpringBootTest
class UpdateFlightSeatsHandlerServiceIntegrationTest {

    private static final String BUSINESS_TRIP_TRAVEL_UUID = "72757221A8E4645C17002DF03754AB66";
    private static final String SINGLE_BOOKING_TRAVEL_UUID = "0F6A7221A8E4645C17002DF03754AB66";
    private static final String TOKYO_TRAVEL_UUID = "786F7221A8E4645C17002DF03754AB66";

    @Autowired
    private TravelService travelService;

    @Autowired
    private PersistenceService dbService;

    @Autowired
    private Environment environment;

    @Test
    @WithMockUser("amy")
    void testUpdateFlightHandlerForAddedBooking() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        // Retrieve some flight to add it to the new booking
        Flight flightBeforeAdded = dbService.run(Select.from(FLIGHT).where(f -> f.ConnectionID().eq("0001"))).first(Flight.class).orElseThrow();
        Integer numberOcSeatsBeforeAdded = flightBeforeAdded.occupiedSeats();
        Integer expectedNrOcSeats = numberOcSeatsBeforeAdded + 1;

        // Query some active entity
        CqnSelect querySelect = Select.from(Travel_.class)
                .where(t -> t.TravelUUID().eq("72757221A8E4645C17002DF03754AB66"))
                .columns(Travel_::TravelUUID, t -> t.to_Booking()
                        .expand(Booking_::BookingUUID, b -> b.to_Flight()
                                .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID,
                                        Flight_::OccupiedSeats)));

        Travel travel = travelService.run(querySelect).single(Travel.class);

        // Compose an updated version of the entity which was retrieved before
        Booking addedBooking = Booking.create();
        addedBooking.bookingUUID("c0adcdc4-47c0-48d9-9787-46a15927c357");
        addedBooking.toFlight(flightKeyOf(flightBeforeAdded));
        travel.toBooking().add(addedBooking);
        addRequiredDataToTravel(travel);

        CqnUpdate queryUpdate = Update.entity(TRAVEL).data(travel);
        travelService.run(queryUpdate);

        assertEquals(expectedNrOcSeats, flight(flightBeforeAdded.airlineID(), flightBeforeAdded.flightDate(), flightBeforeAdded.connectionID()).occupiedSeats());
    }

    @Test
    @WithMockUser("amy")
    void testUpdateFlightHandlerForDeletedBooking() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        // Query some active entity
        CqnSelect querySelect = Select.from(Travel_.class)
                .where(t -> t.TravelUUID().eq("72757221A8E4645C17002DF03754AB66"))
                .columns(Travel_::TravelUUID, t -> t.to_Booking()
                        .expand(Booking_::BookingUUID, b -> b.to_Flight()
                                .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID,
                                        Flight_::OccupiedSeats)));

        Travel travel = travelService.run(querySelect).single(Travel.class);

        // Compose an updated version of the entity which was retrieved before
        Flight flightToBeDeleted = travel.toBooking().getFirst().toFlight();
        Integer numberOcSeatsBeforeAdded = flightToBeDeleted.occupiedSeats();
        Integer expectedNrOcSeats = numberOcSeatsBeforeAdded - 1;
        travel.toBooking().removeFirst();

        addRequiredDataToTravel(travel);

        CqnUpdate queryUpdate = Update.entity(TRAVEL).data(travel);
        travelService.run(queryUpdate);

        assertEquals(expectedNrOcSeats, flight(flightToBeDeleted.airlineID(), flightToBeDeleted.flightDate(), flightToBeDeleted.connectionID()).occupiedSeats());

    }

    @Test
    @WithMockUser("amy")
    void testUpdateFlightHandlerForUpdatedBooking() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        // Query some active entity
        CqnSelect querySelect = Select.from(Travel_.class)
                .where(t -> t.TravelUUID().eq("72757221A8E4645C17002DF03754AB66"))
                .columns(Travel_::TravelUUID, t -> t.to_Booking()
                        .expand(Booking_::BookingUUID, b -> b.to_Flight()
                                .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID,
                                        Flight_::OccupiedSeats)));

        Travel travel = travelService.run(querySelect).single(Travel.class);

        // Get one flight to be updated and get its expected number of occupied seats
        // after update
        List<Booking> bookingActEnt = travel.toBooking();
        Booking bookingToBeUpdated = bookingActEnt.getFirst();
        Flight flightToBeRemoved = bookingToBeUpdated.toFlight();
        Integer flightToBeRemovedExpSeats = flightToBeRemoved.occupiedSeats() - 1;

        // Get some random flight and get its expected number of seats after update
        Flight flightToBeAdded = dbService.run(Select.from(FLIGHT).where(f -> f.ConnectionID().eq("0001"))).first(Flight.class).orElseThrow();
        Integer flightToBeAddedExpSeats = flightToBeAdded.occupiedSeats() + 1;

        // Compose an updated version of the entity which was retrieved before
        Booking newBooking = travel.toBooking().getFirst();
        newBooking.toFlight(flightToBeAdded);
        travel.toBooking().set(0, newBooking);
        addRequiredDataToTravel(travel);

        CqnUpdate queryUpdate = Update.entity(TRAVEL).data(travel);
        travelService.run(queryUpdate);

        assertEquals(flightToBeRemovedExpSeats, flight(flightToBeRemoved.airlineID(), flightToBeRemoved.flightDate(), flightToBeRemoved.connectionID()).occupiedSeats());
        assertEquals(flightToBeAddedExpSeats, flight(flightToBeAdded.airlineID(), flightToBeAdded.flightDate(), flightToBeAdded.connectionID()).occupiedSeats());

    }

    @Test
    @WithMockUser("amy")
    void deletingTravelLowersOccupiedSeatsByOneOnlyOnBookedFlight() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        // Travel 1214 ("Vacation") has a single booking on Sunset Wings flight SW 0002 on 2025-02-13.
        // SW 0002 also operates on 2025-12-11, which must not be touched.
        Flight bookedFlight = flight("SW", LocalDate.of(2025, 2, 13), "0002");
        Flight sameConnectionOtherDate = flight("SW", LocalDate.of(2025, 12, 11), "0002");
        Integer bookedSeatsBefore = bookedFlight.occupiedSeats();
        Integer otherDateSeatsBefore = sameConnectionOtherDate.occupiedSeats();

        travelService.run(Delete.from(TRAVEL)
                .where(t -> t.TravelUUID().eq(SINGLE_BOOKING_TRAVEL_UUID).and(t.IsActiveEntity().eq(true))));

        assertEquals(bookedSeatsBefore - 1, flight(bookedFlight.airlineID(), bookedFlight.flightDate(), bookedFlight.connectionID()).occupiedSeats());
        assertEquals(otherDateSeatsBefore, flight(sameConnectionOtherDate.airlineID(), sameConnectionOtherDate.flightDate(), sameConnectionOtherDate.connectionID()).occupiedSeats());
    }

    @Test
    @WithMockUser("amy")
    void addingBookingToFullyBookedFlightIsRejected() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        Flight fullFlight = flight("SW", LocalDate.of(2025, 2, 12), "0001");
        Integer seatsBefore = fullFlight.occupiedSeats();
        setOccupiedSeats(fullFlight, fullFlight.maximumSeats());
        try {
            Travel travel = travelService.run(Select.from(Travel_.class)
                    .where(t -> t.TravelUUID().eq(BUSINESS_TRIP_TRAVEL_UUID))
                    .columns(Travel_::TravelUUID, t -> t.to_Booking().expand(Booking_::BookingUUID, b -> b.to_Flight()
                            .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID))))
                    .single(Travel.class);
            Booking overbooking = Booking.create();
            overbooking.bookingUUID("5b0c1e7a-2d4f-4c1e-9a8b-3f6d2e1c0a97");
            overbooking.toFlight(flightKeyOf(fullFlight));
            travel.toBooking().add(overbooking);
            addRequiredDataToTravel(travel);

            ServiceException rejected = assertThrows(ServiceException.class,
                    () -> travelService.run(Update.entity(TRAVEL).data(travel)));
            assertEquals(ErrorStatuses.CONFLICT, rejected.getErrorStatus());
            assertEquals(fullFlight.maximumSeats(), flight(fullFlight.airlineID(), fullFlight.flightDate(), fullFlight.connectionID()).occupiedSeats());
        } finally {
            setOccupiedSeats(fullFlight, seatsBefore);
        }
    }

    @Test
    @WithMockUser("amy")
    void deletingTravelNeverDropsOccupiedSeatsBelowZero() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        // Travel 2599 ("Sightseeing in Tokyo, Honshu") has a single booking on OC 0408 on 2025-02-15.
        Flight emptyFlight = flight("OC", LocalDate.of(2025, 2, 15), "0408");
        Integer seatsBefore = emptyFlight.occupiedSeats();
        setOccupiedSeats(emptyFlight, 0);
        try {
            ServiceException rejected = assertThrows(ServiceException.class,
                    () -> travelService.run(Delete.from(TRAVEL).where(
                            t -> t.TravelUUID().eq(TOKYO_TRAVEL_UUID).and(t.IsActiveEntity().eq(true)))));
            assertEquals(ErrorStatuses.CONFLICT, rejected.getErrorStatus());
            assertEquals(0, flight(emptyFlight.airlineID(), emptyFlight.flightDate(), emptyFlight.connectionID()).occupiedSeats());
        } finally {
            setOccupiedSeats(emptyFlight, seatsBefore);
        }
    }

    @Test
    @WithMockUser("amy")
    void rebookingViaBookingFlightFieldsMovesOneSeat() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        Travel travel = travelService.run(Select.from(Travel_.class)
                .where(t -> t.TravelUUID().eq(BUSINESS_TRIP_TRAVEL_UUID))
                .columns(Travel_::TravelUUID, t -> t.to_Booking().expand(Booking_::BookingUUID,
                        Booking_::to_Carrier_AirlineID, Booking_::FlightDate, Booking_::ConnectionID)))
                .single(Travel.class);
        Booking rebooked = travel.toBooking().getFirst();
        Flight previousFlight = flight(rebooked.toCarrierAirlineID(), rebooked.flightDate(), rebooked.connectionID());
        Flight newFlight = flight("SW", LocalDate.of(2025, 2, 12), "0001");
        Integer previousSeats = previousFlight.occupiedSeats();
        Integer newSeats = newFlight.occupiedSeats();

        // SAP Fiori elements' flight value help writes the flight key onto the booking itself
        rebooked.toCarrierAirlineID(newFlight.airlineID());
        rebooked.flightDate(newFlight.flightDate());
        rebooked.connectionID(newFlight.connectionID());
        addRequiredDataToTravel(travel);
        travelService.run(Update.entity(TRAVEL).data(travel));

        assertEquals(previousSeats - 1, flight(previousFlight.airlineID(), previousFlight.flightDate(),
                previousFlight.connectionID()).occupiedSeats());
        assertEquals(newSeats + 1,
                flight(newFlight.airlineID(), newFlight.flightDate(), newFlight.connectionID()).occupiedSeats());
    }

    @Test
    @WithMockUser("amy")
    void rebookingAndAddingBookingInOneSaveCountsEachSeatOnce() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        Travel travel = travelService.run(Select.from(Travel_.class)
                .where(t -> t.TravelUUID().eq(BUSINESS_TRIP_TRAVEL_UUID))
                .columns(Travel_::TravelUUID, t -> t.to_Booking().expand(Booking_::BookingUUID, b -> b.to_Flight()
                        .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID))))
                .single(Travel.class);
        Flight previousFlight = travel.toBooking().getFirst().toFlight();
        Flight newFlight = flight("SW", LocalDate.of(2025, 2, 13), "0002");
        Integer previousSeats = flight(previousFlight.airlineID(), previousFlight.flightDate(),
                previousFlight.connectionID()).occupiedSeats();
        Integer newSeats = newFlight.occupiedSeats();

        travel.toBooking().getFirst().toFlight(flightKeyOf(newFlight));
        Booking addedBooking = Booking.create();
        addedBooking.bookingUUID("9e3a6c21-7b4d-4f80-a1c2-5d8e0f3b6a14");
        addedBooking.toFlight(flightKeyOf(newFlight));
        travel.toBooking().add(addedBooking);
        addRequiredDataToTravel(travel);
        travelService.run(Update.entity(TRAVEL).data(travel));

        assertEquals(previousSeats - 1, flight(previousFlight.airlineID(), previousFlight.flightDate(),
                previousFlight.connectionID()).occupiedSeats());
        assertEquals(newSeats + 2,
                flight(newFlight.airlineID(), newFlight.flightDate(), newFlight.connectionID()).occupiedSeats());
    }

    private Flight flight(String airlineID, LocalDate flightDate, String connectionID) {
        return dbService.run(Select.from(FLIGHT).where(f -> f.AirlineID().eq(airlineID)
                .and(f.FlightDate().eq(flightDate)).and(f.ConnectionID().eq(connectionID))))
                .single(Flight.class);
    }

    @Test
    @WithMockUser("amy")
    void rebookingToSameConnectionOnAnotherDateViaBookingFlightDateMovesOneSeat() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        Travel travel = travelService.run(Select.from(Travel_.class)
                .where(t -> t.TravelUUID().eq(BUSINESS_TRIP_TRAVEL_UUID))
                .columns(Travel_::TravelUUID, t -> t.to_Booking().expand(Booking_::BookingUUID,
                        Booking_::to_Carrier_AirlineID, Booking_::FlightDate, Booking_::ConnectionID)))
                .single(Travel.class);
        Booking rebooked = travel.toBooking().getLast();
        Flight previousFlight = flight(rebooked.toCarrierAirlineID(), rebooked.flightDate(), rebooked.connectionID());
        Flight newFlight = sameConnectionOnAnotherDate(previousFlight);

        rebooked.flightDate(newFlight.flightDate());
        addRequiredDataToTravel(travel);
        travelService.run(Update.entity(TRAVEL).data(travel));

        assertEquals(previousFlight.occupiedSeats() - 1, flight(previousFlight.airlineID(),
                previousFlight.flightDate(), previousFlight.connectionID()).occupiedSeats());
        assertEquals(newFlight.occupiedSeats() + 1,
                flight(newFlight.airlineID(), newFlight.flightDate(), newFlight.connectionID()).occupiedSeats());
    }

    @Test
    @WithMockUser("amy")
    void rebookingToSameConnectionOnAnotherDateViaToFlightMovesOneSeat() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        Travel travel = travelService.run(Select.from(Travel_.class)
                .where(t -> t.TravelUUID().eq(BUSINESS_TRIP_TRAVEL_UUID))
                .columns(Travel_::TravelUUID, t -> t.to_Booking().expand(Booking_::BookingUUID, b -> b.to_Flight()
                        .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID))))
                .single(Travel.class);
        Booking rebooked = travel.toBooking().getLast();
        Flight previousFlight = flight(rebooked.toFlight().airlineID(), rebooked.toFlight().flightDate(),
                rebooked.toFlight().connectionID());
        Flight newFlight = sameConnectionOnAnotherDate(previousFlight);

        rebooked.toFlight(flightKeyOf(newFlight));
        addRequiredDataToTravel(travel);
        travelService.run(Update.entity(TRAVEL).data(travel));

        assertEquals(previousFlight.occupiedSeats() - 1, flight(previousFlight.airlineID(),
                previousFlight.flightDate(), previousFlight.connectionID()).occupiedSeats());
        assertEquals(newFlight.occupiedSeats() + 1,
                flight(newFlight.airlineID(), newFlight.flightDate(), newFlight.connectionID()).occupiedSeats());
        Booking savedBooking = dbService.run(Select.from(BOOKING).where(b -> b.BookingUUID().eq(rebooked.bookingUUID())))
                .single(Booking.class);
        assertEquals(newFlight.flightDate(), savedBooking.flightDate());
        assertEquals(newFlight.connectionID(), savedBooking.connectionID());
    }

    @Test
    @WithMockUser("amy")
    void bookingWithConflictingFlightKeysIsRejected() {
        if (environment.acceptsProfiles(Profiles.of("cloud"))) {
            return; // skip in cloud
        }

        Flight fullFlight = flight("SW", LocalDate.of(2025, 2, 12), "0001");
        Flight flightWithSeats = flight("SW", LocalDate.of(2025, 2, 13), "0002");
        Integer fullFlightSeatsBefore = fullFlight.occupiedSeats();
        setOccupiedSeats(fullFlight, fullFlight.maximumSeats());
        try {
            Travel travel = travelService.run(Select.from(Travel_.class)
                    .where(t -> t.TravelUUID().eq(BUSINESS_TRIP_TRAVEL_UUID))
                    .columns(Travel_::TravelUUID, t -> t.to_Booking().expand(Booking_::BookingUUID, b -> b.to_Flight()
                            .expand(Flight_::AirlineID, Flight_::FlightDate, Flight_::ConnectionID))))
                    .single(Travel.class);
            Booking conflictingBooking = Booking.create();
            conflictingBooking.bookingUUID("c4f1a8e2-6b3d-4e9a-8f2c-7d1e0b5a3c68");
            conflictingBooking.toCarrierAirlineID(fullFlight.airlineID());
            conflictingBooking.flightDate(fullFlight.flightDate());
            conflictingBooking.connectionID(fullFlight.connectionID());
            conflictingBooking.toFlight(flightKeyOf(flightWithSeats));
            travel.toBooking().add(conflictingBooking);
            addRequiredDataToTravel(travel);
            Integer flightWithSeatsBefore = flightWithSeats.occupiedSeats();

            ServiceException rejected = assertThrows(ServiceException.class,
                    () -> travelService.run(Update.entity(TRAVEL).data(travel)));
            assertEquals(ErrorStatuses.BAD_REQUEST, rejected.getErrorStatus());
            assertEquals(fullFlight.maximumSeats(), flight(fullFlight.airlineID(), fullFlight.flightDate(),
                    fullFlight.connectionID()).occupiedSeats());
            assertEquals(flightWithSeatsBefore, flight(flightWithSeats.airlineID(), flightWithSeats.flightDate(),
                    flightWithSeats.connectionID()).occupiedSeats());
        } finally {
            setOccupiedSeats(fullFlight, fullFlightSeatsBefore);
        }
    }

    private Flight sameConnectionOnAnotherDate(Flight flight) {
        return dbService.run(Select.from(FLIGHT).where(f -> f.AirlineID().eq(flight.airlineID())
                .and(f.ConnectionID().eq(flight.connectionID())).and(f.FlightDate().ne(flight.flightDate()))))
                .first(Flight.class).orElseThrow();
    }

    private void setOccupiedSeats(Flight flight, Integer seats) {
        dbService.run(Update.entity(FLIGHT).data(Flight.OCCUPIED_SEATS, seats)
                .where(f -> f.AirlineID().eq(flight.airlineID()).and(f.FlightDate().eq(flight.flightDate()))
                        .and(f.ConnectionID().eq(flight.connectionID()))));
    }

    private static Flight flightKeyOf(Flight flight) {
        Flight key = Flight.create();
        key.airlineID(flight.airlineID());
        key.flightDate(flight.flightDate());
        key.connectionID(flight.connectionID());
        return key;
    }

    private static void addRequiredDataToTravel(Travel travel) {
        travel.beginDate(LocalDate.now().plusDays(1));
        travel.endDate(LocalDate.now().plusDays(2));
    }

}
