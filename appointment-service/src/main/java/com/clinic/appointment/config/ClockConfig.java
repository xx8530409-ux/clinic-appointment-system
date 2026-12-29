package com.clinic.appointment.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Single time source for this service: Asia/Taipei clinic time, independent of
 * the JVM/container default zone (the Dockerfile also pins user.timezone).
 * Tests inject a fixed Clock instead.
 */
@Configuration
public class ClockConfig {

    public static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Taipei");

    @Bean
    public Clock clinicClock() {
        return Clock.system(CLINIC_ZONE);
    }
}
