package com.sap.cap.sflight.processor;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;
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
    private static final String OPEN_TRAVEL_FOR_PROCESSOR = "62657221A8E4645C17002DF03754AB66"; // TravelID 17
    private static final String OPEN_DRAFT_TRAVEL = "61657221A8E4645C17002DF03754AB66"; // TravelID 16
    private static final String ACCEPTED_TRAVEL_FOR_DISCOUNT = "5C657221A8E4645C17002DF03754AB66"; // TravelID 11

    @Autowired
    private MockMvc mockMvc;

    @Test
    @WithMockUser(username = "admin", authorities = "admin")
    void processorCannotReopenCanceledTravelInDraft() throws Exception {
        String draft = "/processor/Travel(TravelUUID='" + CANCELED_TRAVEL_FOR_DISCOUNT + "',IsActiveEntity=false)";
        callAction(CANCELED_TRAVEL_FOR_DISCOUNT, "draftEdit", "{\"PreserveChanges\":true}").andExpect(status().is2xxSuccessful());
        try {
            mockMvc.perform(MockMvcRequestBuilders.patch(draft)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"TravelStatus_code\":\"O\",\"Description\":\"Reopened flight booking\"}"))
                    .andExpect(status().isOk());
            mockMvc.perform(MockMvcRequestBuilders.get(draft)).andExpect(jsonPath("$.TravelStatus_code").value("X"))
                    .andExpect(jsonPath("$.Description").value("Reopened flight booking"));
            mockMvc.perform(MockMvcRequestBuilders.post(draft + "/TravelService.deductDiscount")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"percent\":10}")).andExpect(status().isConflict());
            mockMvc.perform(MockMvcRequestBuilders.post(draft + "/TravelService.acceptTravel")
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isConflict());
        } finally {
            mockMvc.perform(MockMvcRequestBuilders.delete(draft));
        }
    }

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
    @WithMockUser(username = "admin", authorities = "admin")
    void processorCannotResetDiscountAppliedOnActiveTravel() throws Exception {
        String active = "/processor/Travel(TravelUUID='" + OPEN_TRAVEL_FOR_PROCESSOR + "',IsActiveEntity=true)";
        callAction(OPEN_TRAVEL_FOR_PROCESSOR, "deductDiscount", "{\"percent\":10}").andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.patch(active)
                .contentType(MediaType.APPLICATION_JSON).content("{\"DiscountApplied\":false,\"Description\":\"Business trip to SAP TechEd\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.get(active)).andExpect(jsonPath("$.DiscountApplied").value(true))
                .andExpect(jsonPath("$.Description").value("Business trip to SAP TechEd"));
        callAction(OPEN_TRAVEL_FOR_PROCESSOR, "deductDiscount", "{\"percent\":10}").andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = "admin", authorities = "admin")
    void deductDiscountStaysSingleUseForNewTravel() throws Exception {
        String created = mockMvc.perform(MockMvcRequestBuilders.post("/processor/Travel")
                .contentType(MediaType.APPLICATION_JSON).content("{\"DiscountApplied\":true}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String travelUUID = JsonPath.read(created, "$.TravelUUID");
        String draft = "/processor/Travel(TravelUUID='" + travelUUID + "',IsActiveEntity=false)";
        mockMvc.perform(MockMvcRequestBuilders.patch(draft).contentType(MediaType.APPLICATION_JSON)
                .content("{\"BeginDate\":\"2030-06-01\",\"EndDate\":\"2030-06-14\",\"BookingFee\":50,"
                        + "\"to_Agency_AgencyID\":\"070048\",\"to_Customer_CustomerID\":\"000478\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.post(draft + "/TravelService.deductDiscount")
                .contentType(MediaType.APPLICATION_JSON).content("{\"percent\":10}")).andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.post(draft + "/TravelService.draftActivate")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().is2xxSuccessful())
                .andExpect(jsonPath("$.DiscountApplied").value(true));
        mockMvc.perform(MockMvcRequestBuilders.get("/processor/Travel(TravelUUID='" + travelUUID + "',IsActiveEntity=true)"))
                .andExpect(jsonPath("$.DiscountApplied").value(true));
        callAction(travelUUID, "deductDiscount", "{\"percent\":10}").andExpect(status().isConflict());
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

    @Test
    @WithMockUser(username = "admin", authorities = "admin")
    void deductDiscountStaysSingleUseAcrossDraftActivation() throws Exception {
        String draft = "/processor/Travel(TravelUUID='" + OPEN_DRAFT_TRAVEL + "',IsActiveEntity=false)";
        callAction(OPEN_DRAFT_TRAVEL, "draftEdit", "{\"PreserveChanges\":true}").andExpect(status().is2xxSuccessful());
        mockMvc.perform(MockMvcRequestBuilders.post(draft + "/TravelService.deductDiscount")
                .contentType(MediaType.APPLICATION_JSON).content("{\"percent\":10}")).andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.patch(draft)
                .contentType(MediaType.APPLICATION_JSON).content("{\"DiscountApplied\":false,\"BeginDate\":\"2030-06-01\",\"EndDate\":\"2030-06-14\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.post(draft + "/TravelService.deductDiscount")
                .contentType(MediaType.APPLICATION_JSON).content("{\"percent\":10}")).andExpect(status().isConflict());
        mockMvc.perform(MockMvcRequestBuilders.post(draft + "/TravelService.draftActivate")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().is2xxSuccessful());
        mockMvc.perform(MockMvcRequestBuilders.get("/processor/Travel(TravelUUID='" + OPEN_DRAFT_TRAVEL + "',IsActiveEntity=true)"))
                .andExpect(jsonPath("$.DiscountApplied").value(true));
        callAction(OPEN_DRAFT_TRAVEL, "deductDiscount", "{\"percent\":10}").andExpect(status().isConflict());
    }
}
