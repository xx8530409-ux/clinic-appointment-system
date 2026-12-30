package com.clinic.appointment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Create-appointment request body. The patient identity deliberately comes
 * only from the temporary {@code X-Patient-Id} header (stage 3B demo),
 * never from the body — there is intentionally no patientId field here.
 */
@Schema(description = "建立預約請求")
public record CreateAppointmentRequest(
        @Schema(description = "要掛號的排班時段 ID", example = "1")
        @NotNull(message = "scheduleSlotId 不可為空")
        @Positive(message = "scheduleSlotId 必須大於 0")
        Long scheduleSlotId) {
}
