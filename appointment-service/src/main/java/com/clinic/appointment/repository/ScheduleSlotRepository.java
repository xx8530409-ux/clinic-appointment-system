package com.clinic.appointment.repository;

import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    /**
     * Query-API search: OPEN slots of active doctors in active departments whose
     * start (slotDate + startTime) is strictly after "now" ({@code today}/{@code nowTime}):
     * future dates always qualify; today only start times later than now qualify.
     * Optionally restricted to an exact date. Null departmentId/doctorId/exactDate
     * mean "no such filter". Doctor and department are JOIN FETCHed together with
     * the paged query (both many-to-one, so no row multiplication); the count query
     * uses plain joins with the identical predicates (fetch joins are not allowed
     * there), so totalElements always matches the filtered content. All values are
     * bound parameters only — sorting comes from the caller's whitelisted {@link Pageable}.
     */
    @Query(value = """
            select s from ScheduleSlot s
            join fetch s.doctor d
            join fetch d.department dept
            where s.status = :status
              and d.active = true
              and dept.active = true
              and (:departmentId is null or dept.id = :departmentId)
              and (:doctorId is null or d.id = :doctorId)
              and (:exactDate is null or s.slotDate = :exactDate)
              and (s.slotDate > :today
                   or (s.slotDate = :today and s.startTime > :nowTime))
            """,
            countQuery = """
            select count(s) from ScheduleSlot s
            join s.doctor d
            join d.department dept
            where s.status = :status
              and d.active = true
              and dept.active = true
              and (:departmentId is null or dept.id = :departmentId)
              and (:doctorId is null or d.id = :doctorId)
              and (:exactDate is null or s.slotDate = :exactDate)
              and (s.slotDate > :today
                   or (s.slotDate = :today and s.startTime > :nowTime))
            """)
    Page<ScheduleSlot> searchOpenSlots(
            @Param("status") ScheduleSlotStatus status,
            @Param("departmentId") Long departmentId,
            @Param("doctorId") Long doctorId,
            @Param("exactDate") LocalDate exactDate,
            @Param("today") LocalDate today,
            @Param("nowTime") LocalTime nowTime,
            Pageable pageable);

    /**
     * Count of slots starting strictly after now (same date/time rule as the query API).
     * Used by the demo seed: if any future OPEN slot exists, seeding is skipped entirely.
     */
    @Query("""
            select count(s) from ScheduleSlot s
            where s.status = :status
              and (s.slotDate > :today
                   or (s.slotDate = :today and s.startTime > :nowTime))
            """)
    long countFutureOpenSlots(
            @Param("status") ScheduleSlotStatus status,
            @Param("today") LocalDate today,
            @Param("nowTime") LocalTime nowTime);
}
