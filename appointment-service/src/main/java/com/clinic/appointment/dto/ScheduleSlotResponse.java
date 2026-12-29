package com.clinic.appointment.dto;

import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Schedule slot API view. Field names follow the {@link ScheduleSlot} entity.
 * {@code remainingCount} is derived as {@code capacity - reservedCount} and
 * never negative: anomalous data (reservedCount &gt; capacity) reports 0 here
 * and is logged by the service layer instead of being silently fixed in DB.
 */
public record ScheduleSlotResponse(
        Long id,
        Long departmentId,
        String departmentCode,
        String departmentName,
        Long doctorId,
        String doctorName,
        LocalDate slotDate,
        LocalTime startTime,
        LocalTime endTime,
        int capacity,
        int reservedCount,
        int remainingCount,
        ScheduleSlotStatus status) {

    public static ScheduleSlotResponse from(ScheduleSlot slot) {
        Doctor doctor = slot.getDoctor();
        Department department = doctor.getDepartment();
        int remaining = Math.max(0, slot.getCapacity() - slot.getReservedCount());
        return new ScheduleSlotResponse(
                slot.getId(),
                department.getId(),
                department.getCode(),
                department.getName(),
                doctor.getId(),
                doctor.getName(),
                slot.getSlotDate(),
                slot.getStartTime(),
                slot.getEndTime(),
                slot.getCapacity(),
                slot.getReservedCount(),
                remaining,
                slot.getStatus());
    }
}
