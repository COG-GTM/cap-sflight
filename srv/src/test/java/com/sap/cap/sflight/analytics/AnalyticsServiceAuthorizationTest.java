package com.sap.cap.sflight.analytics;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@SpringBootTest
@AutoConfigureMockMvc
class AnalyticsServiceAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @ValueSource(strings = { "Travels", "Bookings", "BookingStatus", "$metadata" })
    void anonymousRequestIsRejected(String path) throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/analytics/" + path)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = { "Travels?$top=1", "Bookings?$top=1", "BookingStatus", "$metadata" })
    @WithMockUser("rose")
    void authenticatedUserCanRead(String path) throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.get("/analytics/" + path)).andExpect(status().isOk());
    }
}
