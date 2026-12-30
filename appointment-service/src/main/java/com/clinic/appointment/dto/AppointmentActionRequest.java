package com.clinic.appointment.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Optional request body shared by cancel / check-in / complete.
 * The body itself is optional (empty body is accepted). {@code reason} is
 * trimmed by the service layer; a blank reason becomes null and a trimmed
 * reason longer than 500 characters is rejected with HTTP 400.
 * There is intentionally no patientId field — patient identity (stage 3B
 * demo) comes only from the {@code X-Patient-Id} header.
 */
@Schema(description = "預約動作請求（可省略 body，或只傳 reason）")
public record AppointmentActionRequest(
        @Schema(description = "動作原因（可選，去前後空白後存入歷史；空白視為未填，最長 500 字）", example = "臨時有事")
        String reason) {
}
