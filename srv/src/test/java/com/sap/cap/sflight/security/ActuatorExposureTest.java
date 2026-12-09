package com.sap.cap.sflight.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ActuatorExposureTest {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @ValueSource(strings = { "/actuator/env", "/actuator/heapdump", "/actuator/configprops",
            "/actuator/threaddump", "/actuator/loggers", "/actuator/beans", "/actuator/mappings" })
    void sensitiveActuatorEndpointsAreNotExposedEvenToTravelServiceAdmin(String path) throws Exception {
        mockMvc.perform(get(path).with(httpBasic("admin", "admin"))).andExpect(status().isNotFound());
    }

    @Test
    void infoEndpointStaysExposedToSignedInUsers() throws Exception {
        mockMvc.perform(get("/actuator/info").with(httpBasic("admin", "admin"))).andExpect(status().isOk());
    }

    @Test
    void healthEndpointStaysPublicForPlatformProbes() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
