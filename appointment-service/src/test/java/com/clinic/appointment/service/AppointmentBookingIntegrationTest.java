package com.clinic.appointment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.ConflictException;
import com.clinic.appointment.api.ForbiddenException;
import com.clinic.appointment.domain.AppointmentStatus;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.AppointmentResponse;
import com.clinic.appointment.repository.AppointmentHistoryRepository;
import com.clinic.appointment.repository.AppointmentRepository;
import com.clinic.appointment.repository.DepartmentRepository;
import com.clinic.appointment.repository.DoctorRepository;
import com.clinic.appointment.repository.ScheduleSlotRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * End-to-end booking flow against real JPA/H2 with the real services
 * (non-transactional test, tables cleaned before each test so the
 * services' own transactions commit exactly as in production).
 * Future slots are relative to the runner's "today" (+30 days), so
 * already-started checks never depend on the execution time of day.
 */
@SpringBootTest
@ActiveProfiles("test")
class AppointmentBookingIntegrationTest {

    @Autowired
    private AppointmentCommandService commandService;
    @Autowired
    private AppointmentQueryService queryService;
    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    private DoctorRepository doctorRepository;
    @Autowired
    private ScheduleSlotRepository scheduleSlotRepository;
    @Autowired
    private AppointmentRepository appointmentRepository;
    @Autowired
    private AppointmentHistoryRepository historyRepository;

    @BeforeEach
    void cleanTables() {
        historyRepository.deleteAll();
        appointmentRepository.deleteAll();
        scheduleSlotRepository.deleteAll();
        doctorRepository.deleteAll();
        departmentRepository.deleteAll();
    }

    @Test
    void createPersistsSnapshotHistoryAndReservedCount() {
        ScheduleSlot slot = saveSlot(10, 3, ScheduleSlotStatus.OPEN,
                LocalDate.now().plusDays(30), LocalTime.of(9, 0));

        AppointmentResponse response = commandService.createAppointment(1L, slot.getId());

        assertEquals(AppointmentStatus.BOOKED, response.status());
        assertEquals(1L, response.patientId());
        assertEquals(slot.getId(), response.scheduleSlotId());
        assertEquals("家醫科", response.departmentNameSnapshot());
        assertEquals("Dr. Lin", response.doctorNameSnapshot());
        assertEquals(slot.getSlotDate(), response.slotDateSnapshot());
        assertNotNull(response.bookedAt());
        assertNotNull(response.createdAt());
        assertEquals(4, scheduleSlotRepository.findById(slot.getId()).orElseThrow().getReservedCount());

        var histories = historyRepository.findByAppointmentIdOrderByChangedAtAscIdAsc(response.id());
        assertEquals(1, histories.size());
        assertNull(histories.get(0).getFromStatus());
        assertEquals(AppointmentStatus.BOOKED, histories.get(0).getToStatus());
        assertEquals("PATIENT:1", histories.get(0).getChangedBy());
        // Same clock instant was used; H2 timestamp rounding may shift it by <1 microsecond.
        assertTrue(!histories.get(0).getChangedAt().isBefore(response.bookedAt().minusSeconds(1))
                && !histories.get(0).getChangedAt().isAfter(response.bookedAt().plusSeconds(1)));
    }

    @Test
    void cancelReleasesSeatAndSamePatientCanRebook() {
        ScheduleSlot slot = saveSlot(10, 0, ScheduleSlotStatus.OPEN,
                LocalDate.now().plusDays(30), LocalTime.of(9, 0));
        AppointmentResponse created = commandService.createAppointment(1L, slot.getId());

        AppointmentResponse cancelled = commandService.cancelAppointment(1L, created.id(), "臨時有事");

        assertEquals(AppointmentStatus.CANCELLED, cancelled.status());
        assertNotNull(cancelled.cancelledAt());
        assertEquals(0, scheduleSlotRepository.findById(slot.getId()).orElseThrow().getReservedCount());

        AppointmentResponse rebooked = commandService.createAppointment(1L, slot.getId());
        assertEquals(AppointmentStatus.BOOKED, rebooked.status());
        assertTrue(!rebooked.id().equals(created.id()));
        assertEquals(1, scheduleSlotRepository.findById(slot.getId()).orElseThrow().getReservedCount());
    }

    @Test
    void duplicateAndFullAreRejectedWithoutSideEffects() {
        ScheduleSlot slot = saveSlot(1, 0, ScheduleSlotStatus.OPEN,
                LocalDate.now().plusDays(30), LocalTime.of(9, 0));
        commandService.createAppointment(1L, slot.getId());

        ConflictException duplicate = assertThrows(ConflictException.class,
                () -> commandService.createAppointment(1L, slot.getId()));
        assertEquals("DUPLICATE_APPOINTMENT", duplicate.getErrorCode());

        ConflictException full = assertThrows(ConflictException.class,
                () -> commandService.createAppointment(2L, slot.getId()));
        assertEquals("SCHEDULE_SLOT_FULL", full.getErrorCode());

        assertEquals(1, scheduleSlotRepository.findById(slot.getId()).orElseThrow().getReservedCount());
        assertEquals(1, appointmentRepository.count());
        assertEquals(1, historyRepository.count());
    }

    @Test
    void checkInThenCompleteFlowWritesOrderedHistories() {
        ScheduleSlot slot = saveSlot(10, 0, ScheduleSlotStatus.OPEN,
                LocalDate.now().plusDays(30), LocalTime.of(9, 0));
        Doctor doctor = slot.getDoctor();
        AppointmentResponse created = commandService.createAppointment(1L, slot.getId());

        // BOOKED cannot complete directly.
        assertEquals("INVALID_APPOINTMENT_STATUS", assertThrows(ConflictException.class,
                () -> commandService.completeAppointment(created.id(), null)).getErrorCode());

        AppointmentResponse checkedIn = commandService.checkInAppointment(created.id(), null);
        assertEquals(AppointmentStatus.CHECKED_IN, checkedIn.status());

        AppointmentResponse completed = commandService.completeAppointment(created.id(), null);
        assertEquals(AppointmentStatus.COMPLETED, completed.status());

        var histories = queryService.listMyAppointmentHistory(1L, created.id());
        assertEquals(List.of(AppointmentStatus.BOOKED, AppointmentStatus.CHECKED_IN, AppointmentStatus.COMPLETED),
                histories.stream().map(h -> h.toStatus()).toList());
        assertEquals("PATIENT:1", histories.get(0).changedBy());
        assertEquals("RECEPTIONIST", histories.get(1).changedBy());
        assertEquals("DOCTOR:" + doctor.getId(), histories.get(2).changedBy());
    }

    @Test
    void invalidTransitionsAndBlankOrLongReasonBehave() {
        ScheduleSlot slot = saveSlot(10, 0, ScheduleSlotStatus.OPEN,
                LocalDate.now().plusDays(30), LocalTime.of(9, 0));
        AppointmentResponse created = commandService.createAppointment(1L, slot.getId());
        commandService.cancelAppointment(1L, created.id(), "   ");

        var histories = historyRepository.findByAppointmentIdOrderByChangedAtAscIdAsc(created.id());
        assertEquals(2, histories.size());
        assertNull(histories.get(1).getReason());
        assertEquals(0, scheduleSlotRepository.findById(slot.getId()).orElseThrow().getReservedCount());

        // Cancelled cannot check in / re-cancel (no second seat release).
        assertEquals("INVALID_APPOINTMENT_STATUS", assertThrows(ConflictException.class,
                () -> commandService.checkInAppointment(created.id(), null)).getErrorCode());
        assertEquals("INVALID_APPOINTMENT_STATUS", assertThrows(ConflictException.class,
                () -> commandService.cancelAppointment(1L, created.id(), null)).getErrorCode());
        assertEquals(0, scheduleSlotRepository.findById(slot.getId()).orElseThrow().getReservedCount());
        assertEquals(2, historyRepository.count());
    }

    @Test
    void reasonOver500CharsRejectedAndStatusUnchanged() {
        ScheduleSlot slot = saveSlot(10, 0, ScheduleSlotStatus.OPEN,
                LocalDate.now().plusDays(30), LocalTime.of(9, 0));
        AppointmentResponse created = commandService.createAppointment(1L, slot.getId());

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> commandService.cancelAppointment(1L, created.id(), "a".repeat(501)));
        assertEquals("INVALID_PARAMETER", ex.getErrorCode());

        assertEquals(AppointmentStatus.BOOKED,
                appointmentRepository.findById(created.id()).orElseThrow().getStatus());
        assertEquals(1, scheduleSlotRepository.findById(slot.getId()).orElseThrow().getReservedCount());
        assertEquals(1, historyRepository.count());
    }

    @Test
    void pastSlotAndClosedSlotRejected() {
        ScheduleSlot past = saveSlot(10, 0, ScheduleSlotStatus.OPEN,
                LocalDate.now().minusDays(1), LocalTime.of(9, 0));
        assertEquals("SCHEDULE_SLOT_ALREADY_STARTED", assertThrows(ConflictException.class,
                () -> commandService.createAppointment(1L, past.getId())).getErrorCode());

        ScheduleSlot closed = saveSlot(10, 0, ScheduleSlotStatus.CLOSED,
                LocalDate.now().plusDays(30), LocalTime.of(10, 0));
        assertEquals("SCHEDULE_SLOT_NOT_BOOKABLE", assertThrows(ConflictException.class,
                () -> commandService.createAppointment(1L, closed.getId())).getErrorCode());
        assertEquals(0, appointmentRepository.count());
    }

    @Test
    void myAppointmentsOnlyMineAndOwnershipEnforced() {
        ScheduleSlot slot = saveSlot(10, 0, ScheduleSlotStatus.OPEN,
                LocalDate.now().plusDays(30), LocalTime.of(9, 0));
        AppointmentResponse mine = commandService.createAppointment(1L, slot.getId());
        commandService.createAppointment(2L, slot.getId());

        var page = queryService.listMyAppointments(1L, null, 0, 20, null);
        assertEquals(1, page.getTotalElements());
        assertEquals(mine.id(), page.getContent().get(0).id());
        assertEquals(1L, page.getContent().get(0).patientId());

        assertEquals("FORBIDDEN", assertThrows(ForbiddenException.class,
                () -> queryService.getMyAppointment(2L, mine.id())).getErrorCode());
        assertEquals("FORBIDDEN", assertThrows(ForbiddenException.class,
                () -> queryService.listMyAppointmentHistory(2L, mine.id())).getErrorCode());
        assertEquals("FORBIDDEN", assertThrows(ForbiddenException.class,
                () -> commandService.cancelAppointment(2L, mine.id(), null)).getErrorCode());
    }

    private static final java.util.concurrent.atomic.AtomicLong SLOT_SEQ =
            new java.util.concurrent.atomic.AtomicLong();

    private ScheduleSlot saveSlot(int capacity, int reserved, ScheduleSlotStatus status,
                                  LocalDate date, LocalTime start) {
        // Unique department code per slot so one test may save several slots.
        Department department = departmentRepository.save(
                new Department("FAMILY" + SLOT_SEQ.incrementAndGet(), "家醫科", null, true));
        Doctor doctor = doctorRepository.save(new Doctor(department, "Dr. Lin", null, true));
        return scheduleSlotRepository.save(new ScheduleSlot(
                doctor, date, start, start.plusMinutes(30), capacity, reserved, status));
    }
}
