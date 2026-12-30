package com.clinic.appointment.repository;

import com.clinic.appointment.domain.Appointment;
import com.clinic.appointment.domain.AppointmentStatus;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    /** Single appointment with its slot fetched together (DTO needs scheduleSlotId; no per-row query). */
    @Override
    @EntityGraph(attributePaths = "scheduleSlot")
    Optional<Appointment> findById(Long id);

    @EntityGraph(attributePaths = "scheduleSlot")  // 避免N+1
    Page<Appointment> findByPatientId(Long patientId, Pageable pageable);

    @EntityGraph(attributePaths = "scheduleSlot")
    Page<Appointment> findByPatientIdAndStatus(Long patientId, AppointmentStatus status, Pageable pageable);

    /**
     * Duplicate-booking check: same patient already holds an appointment in
     * one of {@code statuses} (BOOKED / CHECKED_IN) for the same slot.
     * Cancelled appointments deliberately do not block re-booking.
     */
    @Query("""
            select count(a) > 0 from Appointment a
            where a.patientId = :patientId
              and a.scheduleSlot.id = :scheduleSlotId
              and a.status in :statuses
            """)
    boolean existsByPatientIdAndScheduleSlotIdAndStatusIn(
            @Param("patientId") Long patientId,
            @Param("scheduleSlotId") Long scheduleSlotId,
            @Param("statuses") Collection<AppointmentStatus> statuses);
}
