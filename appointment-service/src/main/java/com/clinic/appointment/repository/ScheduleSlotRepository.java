package com.clinic.appointment.repository;

import com.clinic.appointment.domain.ScheduleSlot;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Schedule queries fetch doctor (and its department) eagerly via EntityGraph.
 * Both associations are many-to-one, so the fetch join does not multiply rows
 * and pagination/sorting remain correct.
 */
public interface ScheduleSlotRepository extends JpaRepository<ScheduleSlot, Long> {

    @Override
    @EntityGraph(attributePaths = {"doctor", "doctor.department"}) // 避免N+1
    Optional<ScheduleSlot> findById(Long id);

    /** Natural-key existence check used by the idempotent demo seed. */
    boolean existsByDoctorIdAndSlotDateAndStartTime(Long doctorId, LocalDate slotDate, LocalTime startTime);

    @EntityGraph(attributePaths = {"doctor", "doctor.department"})
    Page<ScheduleSlot> findByDoctor_Department_IdAndDoctor_IdAndSlotDate(
            Long departmentId, Long doctorId, LocalDate slotDate, Pageable pageable);

    @EntityGraph(attributePaths = {"doctor", "doctor.department"})
    Page<ScheduleSlot> findByDoctor_Department_IdAndSlotDate(Long departmentId, LocalDate slotDate, Pageable pageable);

    @EntityGraph(attributePaths = {"doctor", "doctor.department"})
    Page<ScheduleSlot> findByDoctor_IdAndSlotDate(Long doctorId, LocalDate slotDate, Pageable pageable);

    @EntityGraph(attributePaths = {"doctor", "doctor.department"})
    Page<ScheduleSlot> findBySlotDate(LocalDate slotDate, Pageable pageable);
}
