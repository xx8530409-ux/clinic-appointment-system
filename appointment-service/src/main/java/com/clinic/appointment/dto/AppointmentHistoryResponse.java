package com.clinic.appointment.dto;

import com.clinic.appointment.domain.AppointmentHistory;
import com.clinic.appointment.domain.AppointmentStatus;
import java.time.LocalDateTime;

/** Appointment status-history API view. {@code fromStatus} is null for the initial BOOKED row. */
public record AppointmentHistoryResponse(
        Long id,
        Long appointmentId,
        AppointmentStatus fromStatus,
        AppointmentStatus toStatus,
        String changedBy,
        String reason,
        LocalDateTime changedAt) {

    public static AppointmentHistoryResponse from(AppointmentHistory history) {
        // getId() on the LAZY appointment proxy does not initialize it.
        return from(history, history.getAppointment().getId());
    }

    /** Variant taking the appointment id explicitly, so no other appointment association is loaded. */
    public static AppointmentHistoryResponse from(AppointmentHistory history, Long appointmentId) {
        return new AppointmentHistoryResponse(
                history.getId(),
                appointmentId,
                history.getFromStatus(),
                history.getToStatus(),
                history.getChangedBy(),
                history.getReason(),
                history.getChangedAt());
    }
}
