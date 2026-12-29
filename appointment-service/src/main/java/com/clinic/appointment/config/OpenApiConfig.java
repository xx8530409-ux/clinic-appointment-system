package com.clinic.appointment.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI metadata for the appointment-service query APIs (stage 3A, read-only). */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI appointmentOpenAPI() {
        return new OpenAPI()
                // Relative server URL: Swagger UI resolves it against the page origin,
                // so Execute works both via the gateway (localhost:18080) and direct
                // (localhost:8081). Without this, SpringDoc derives an absolute server
                // from the request Host — through the gateway that is the Docker-internal
                // "appointment-service:8081", which browsers cannot resolve.
                .servers(List.of(new Server().url("/").description("目前頁面來源（相對路徑）")))
                .info(new Info()
                        .title("Appointment Service API")
                        .version("v1")
                        .description("科別、醫師與排班時段唯讀查詢 API（第三階段 A）。掛號等寫入流程尚未實作。"));
    }
}
