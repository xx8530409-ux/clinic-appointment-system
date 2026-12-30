package com.clinic.appointment;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies SpringDoc is wired (Boot 4.1.1 + SpringDoc 3.1.1) and documents query (3A) and booking (3B) endpoints. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiEndpointTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void apiDocsAreServedAndContainQueryEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/departments'].get.summary").value("查詢科別清單"))
                .andExpect(jsonPath("$.paths['/api/v1/doctors'].get.summary").value("查詢醫師清單"))
                .andExpect(jsonPath("$.paths['/api/v1/schedule-slots'].get.summary").value("查詢排班清單（分頁）"))
                .andExpect(jsonPath("$.paths['/api/v1/schedule-slots/{id}'].get.summary").value("查詢單一排班時段"));
    }

    @Test
    void apiDocsAreServedAndContainBookingEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/appointments'].post.summary").value("建立預約"))
                .andExpect(jsonPath("$.paths['/api/v1/appointments/me'].get.summary").value("查自己的預約"))
                .andExpect(jsonPath("$.paths['/api/v1/appointments/{id}'].get.summary").value("查單一預約"))
                .andExpect(jsonPath("$.paths['/api/v1/appointments/{id}/history'].get.summary").value("查預約狀態歷史"))
                .andExpect(jsonPath("$.paths['/api/v1/appointments/{id}/cancel'].post.summary").value("取消預約"))
                .andExpect(jsonPath("$.paths['/api/v1/appointments/{id}/check-in'].post.summary").value("櫃台報到"))
                .andExpect(jsonPath("$.paths['/api/v1/appointments/{id}/complete'].post.summary").value("醫師完成看診"));
    }

    /**
     * The server URL must stay relative ("/") so Swagger UI Execute resolves against
     * the page origin (gateway 18080 or direct 8081). A request-derived absolute URL
     * would leak the Docker-internal host "appointment-service:8081" to browsers.
     */
    @Test
    void apiDocsServerIsRelativeAndContainsNoHardcodedHost() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.servers").isArray())
                .andExpect(jsonPath("$.servers.length()").value(1))
                .andExpect(jsonPath("$.servers[0].url").value("/"))
                .andExpect(content().string(not(containsString("appointment-service"))))
                .andExpect(content().string(not(containsString("localhost:18080"))))
                .andExpect(content().string(not(containsString("localhost:8081"))));
    }
}
