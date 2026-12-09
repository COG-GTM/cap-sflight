package com.sap.cap.sflight.processor;

import static cds.gen.travelservice.TravelService_.TRAVEL;
import static java.lang.Boolean.TRUE;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

import com.sap.cds.services.persistence.PersistenceService;
import org.springframework.stereotype.Component;

import com.sap.cds.Result;
import com.sap.cds.ql.Update;
import com.sap.cds.ql.cqn.CqnUpdate;
import com.sap.cds.services.ErrorStatuses;
import com.sap.cds.services.ServiceException;
import com.sap.cds.services.EventContext;
import com.sap.cds.services.draft.DraftService;
import com.sap.cds.services.handler.EventHandler;
import com.sap.cds.services.handler.annotations.Before;
import com.sap.cds.services.handler.annotations.On;
import com.sap.cds.services.handler.annotations.ServiceName;

import cds.gen.travelservice.TravelDeductDiscountContext;
import cds.gen.travelservice.Travel;
import cds.gen.travelservice.TravelService_;
import cds.gen.travelservice.Travel_;

@Component
@ServiceName(TravelService_.CDS_NAME)
public class DeductDiscountHandler implements EventHandler {

	private static final String TRAVEL_STATUS_OPEN = "O";

	private final DraftService draftService;
	private final PersistenceService persistenceService;

	public DeductDiscountHandler(DraftService draftService, PersistenceService persistenceService) {
		this.draftService = draftService;
		this.persistenceService = persistenceService;
	}

	// TravelStatus and DiscountApplied are @readonly, which CAP Java does not enforce on DRAFT_NEW/DRAFT_PATCH;
	// only the privileged updates in acceptTravel/rejectTravel/deductDiscount may set them.
	@Before(event = { DraftService.EVENT_DRAFT_NEW, DraftService.EVENT_DRAFT_PATCH }, entity = Travel_.CDS_NAME)
	public void protectActionControlledFields(EventContext context, List<Travel> travels) {
		if (!context.getUserInfo().isPrivileged()) {
			travels.forEach(travel -> {
				travel.remove(Travel.DISCOUNT_APPLIED);
				travel.remove(Travel.TRAVEL_STATUS_CODE);
			});
		}
	}

	@On(entity = Travel_.CDS_NAME)
	public void deductDiscount(final TravelDeductDiscountContext context) {

		Travel travel = draftService.run(context.cqn()).single(Travel.class);
		checkDiscountAllowed(travel);

		BigDecimal discount = BigDecimal.valueOf(context.percent())
				.divide(BigDecimal.valueOf(100), new MathContext(3));

		BigDecimal deductedBookingFee = travel.bookingFee().subtract(travel.bookingFee().multiply(discount))
				.round(new MathContext(3));
		BigDecimal deductedTotalPrice = travel.totalPrice().subtract(travel.totalPrice().multiply(discount));

		travel.bookingFee(deductedBookingFee);
		travel.totalPrice(deductedTotalPrice);
		travel.discountApplied(true);

		Travel update = Travel.create();
		update.totalPrice(deductedTotalPrice);
		update.bookingFee(deductedBookingFee);
		update.discountApplied(true);


		Result result = context.getCdsRuntime().requestContext().privilegedUser().run(ctx -> {
			// only update an Open travel that has not been discounted yet, so concurrent calls cannot both apply
			//throw exception if travel.getIsActiveEntity is null!.
			if (TRUE.equals(travel.isActiveEntity())) {
				CqnUpdate updateCqn = Update.entity(TRAVEL)
						.where(t -> t.TravelUUID().eq(travel.travelUUID())
								.and(t.TravelStatus_code().eq(TRAVEL_STATUS_OPEN))
								.and(t.DiscountApplied().isNull().or(t.DiscountApplied().eq(false)))).data(update);
				return persistenceService.run(updateCqn);
			} else {
				CqnUpdate updateCqn = Update.entity(TRAVEL)
						.where(t -> t.TravelUUID().eq(travel.travelUUID()).and(t.IsActiveEntity().eq(travel.isActiveEntity()))
								.and(t.TravelStatus_code().eq(TRAVEL_STATUS_OPEN))
								.and(t.DiscountApplied().isNull().or(t.DiscountApplied().eq(false)))).data(update);
				return draftService.patchDraft(updateCqn);
			}
		});
		if (result.rowCount() == 0) {
			throw new ServiceException(ErrorStatuses.CONFLICT, "error.travel.discount.applied", travel.travelID());
		}

		context.result(travel);
		context.setCompleted();
	}

	private static void checkDiscountAllowed(Travel travel) {
		if (!TRAVEL_STATUS_OPEN.equals(travel.travelStatusCode())) {
			throw new IllegalTravelStatusException("error.travel.status.unexpected", travel.travelID(),
					TRAVEL_STATUS_OPEN, travel.travelStatusCode());
		}
		if (travel.bookingFee() == null) {
			throw new ServiceException(ErrorStatuses.NOT_FOUND, "error.travel.discount.nobookingfee", travel.travelID());
		}
		if (TRUE.equals(travel.discountApplied())) {
			throw new ServiceException(ErrorStatuses.CONFLICT, "error.travel.discount.applied", travel.travelID());
		}
	}
}
