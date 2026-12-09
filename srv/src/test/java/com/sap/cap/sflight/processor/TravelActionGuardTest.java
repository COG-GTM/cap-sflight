package com.sap.cap.sflight.processor;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@SpringBootTest
@AutoConfigureMockMvc
class TravelActionGuardTest {

    private static final String OPEN_TRAVEL_FOR_ACCEPT = "53657221A8E4645C17002DF03754AB66"; // TravelID 2
    private static final String OPEN_TRAVEL_FOR_DISCOUNT = "54657221A8E4645C17002DF03754AB66"; // TravelID 3
    private static final String CANCELED_TRAVEL = "56657221A8E4645C17002DF03754AB66"; // TravelID 5
    private static final String ACCEPTED_TRAVEL = "59657221A8E4645C17002DF03754AB66"; // TravelID 8
    private static final String CANCELED_TRAVEL_FOR_DISCOUNT = "5B657221A8E4645C17002DF03754AB66"; // TravelID 10
    private static final String ACCEPTED_TRAVEL_FOR_DISCOUNT = "5C657221A8E4645C17002DF03754AB66"; // TravelID 11

    @Autowired
    private MockMvc mockMvc;

    private ResultActions callAction(String travelUUID, String action, String body) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders
                .post("/processor/Travel(TravelUUID='" + travelUUID + "',IsActiveEntity=true)/TravelService." + action)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @WithMockUser(username = "martha", authorities = "reviewer")
    void acceptTravelOnlyFromOpen() throws Exception {
        callAction(OPEN_TRAVEL_FOR_ACCEPT, "acceptTravel", "{}").andExpect(status().is2xxSuccessful());
        callAction(OPEN_TRAVEL_FOR_ACCEPT, "acceptTravel", "{}").andExpect(status().isConflict());
        callAction(CANCELED_TRAVEL, "acceptTravel", "{}").andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = "martha", authorities = "reviewer")
    void rejectTravelOnlyFromOpen() throws Exception {
        callAction(ACCEPTED_TRAVEL, "rejectTravel", "{}").andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = "martha", authorities = "reviewer")
    void deductDiscountOnlyOnceOnOpenTravel() throws Exception {
        callAction(OPEN_TRAVEL_FOR_DISCOUNT, "deductDiscount", "{\"percent\":10}").andExpect(status().isOk())
                .andExpect(jsonPath("$.DiscountApplied").value(true));
        callAction(OPEN_TRAVEL_FOR_DISCOUNT, "deductDiscount", "{\"percent\":10}").andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = "martha", authorities = "reviewer")
    void deductDiscountRejectedOnAcceptedOrCanceledTravel() throws Exception {
        callAction(ACCEPTED_TRAVEL_FOR_DISCOUNT, "deductDiscount", "{\"percent\":10}").andExpect(status().isConflict());
        callAction(CANCELED_TRAVEL_FOR_DISCOUNT, "deductDiscount", "{\"percent\":10}").andExpect(status().isConflict());
    }

    @Test
    @WithMockUser("rose")
    void bookingStatusIsReadOnlyInAnalyticsService() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/analytics/BookingStatus")).andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.patch("/analytics/BookingStatus('B')")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Waitlisted\"}"))
                .andExpect(status().is4xxClientError());
        mockMvc.perform(MockMvcRequestBuilders.delete("/analytics/BookingStatus('X')"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    @WithMockUser(username = "admin", authorities = "admin")
    void bookingStatusIsReadOnlyEvenForAdmin() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post("/analytics/BookingStatus")
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"W\",\"name\":\"Waitlisted\"}"))
                .andExpect(status().is4xxClientError());
        mockMvc.perform(MockMvcRequestBuilders.get("/analytics/BookingStatus('B')"))
                .andExpect(jsonPath("$.name").value("Booked"));
    }
}
