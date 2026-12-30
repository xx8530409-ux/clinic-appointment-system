package com.clinic.appointment.dto;

import com.clinic.appointment.domain.Appointment;
import com.clinic.appointment.domain.AppointmentStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Appointment API view. {@code scheduleSlotId} comes from the associated
 * slot, which query methods fetch together (EntityGraph) to avoid N+1.
 * Snapshot fields freeze department/doctor/date/time at booking time.
 */
public record AppointmentResponse(
        Long id,
        Long scheduleSlotId,
        Long patientId,
        AppointmentStatus status,
        String departmentNameSnapshot,
        String doctorNameSnapshot,
        LocalDate slotDateSnapshot,
        LocalTime startTimeSnapshot,
        LocalTime endTimeSnapshot,
        LocalDateTime bookedAt,
        LocalDateTime cancelledAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static AppointmentResponse from(Appointment appointment) {
        return new AppointmentResponse(
                appointment.getId(),
                appointment.getScheduleSlot().getId(),
                appointment.getPatientId(),
                appointment.getStatus(),
                appointment.getDepartmentNameSnapshot(),
                appointment.getDoctorNameSnapshot(),
                appointment.getSlotDateSnapshot(),
                appointment.getStartTimeSnapshot(),
                appointment.getEndTimeSnapshot(),
                appointment.getBookedAt(),
                appointment.getCancelledAt(),
                appointment.getCreatedAt(),
                appointment.getUpdatedAt());
    }
}
