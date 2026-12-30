package com.clinic.appointment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.ConflictException;
import com.clinic.appointment.api.ForbiddenException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.Appointment;
import com.clinic.appointment.domain.AppointmentHistory;
import com.clinic.appointment.domain.AppointmentStatus;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.AppointmentResponse;
import com.clinic.appointment.repository.AppointmentHistoryRepository;
import com.clinic.appointment.repository.AppointmentRepository;
import com.clinic.appointment.repository.ScheduleSlotRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

/** Fixed clinic clock 2026-12-30 11:00 Asia/Taipei: time rules never depend on the runner's clock. */
class AppointmentCommandServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);
    private static final LocalDateTime NOW = LocalDateTime.of(TODAY, LocalTime.of(11, 0));
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);

    private AppointmentRepository appointmentRepository;
    private AppointmentHistoryRepository historyRepository;
    private ScheduleSlotRepository scheduleSlotRepository;
    private AppointmentCommandService service;

    @BeforeEach
    void setUp() {
        appointmentRepository = Mockito.mock(AppointmentRepository.class);
        historyRepository = Mockito.mock(AppointmentHistoryRepository.class);
        scheduleSlotRepository = Mockito.mock(ScheduleSlotRepository.class);
        when(appointmentRepository.save(any(Appointment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        service = new AppointmentCommandService(
                appointmentRepository, historyRepository, scheduleSlotRepository, FIXED_CLOCK);
    }

    // ---------- create ----------

    @Test
    void createSuccessReservesSeatSnapshotsAndWritesFirstHistory() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 3);
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(slot));
        when(appointmentRepository.existsByPatientIdAndScheduleSlotIdAndStatusIn(
                eq(7L), eq(101L), any())).thenReturn(false);

        AppointmentResponse response = service.createAppointment(7L, 101L);

        assertEquals(4, slot.getReservedCount());
        assertEquals(7L, response.patientId());
        assertEquals(101L, response.scheduleSlotId());
        assertEquals(AppointmentStatus.BOOKED, response.status());
        assertEquals("家醫科", response.departmentNameSnapshot());
        assertEquals("Dr. Lin", response.doctorNameSnapshot());
        assertEquals(TODAY.plusDays(1), response.slotDateSnapshot());
        assertEquals(LocalTime.of(9, 0), response.startTimeSnapshot());
        assertEquals(LocalTime.of(9, 30), response.endTimeSnapshot());
        assertEquals(NOW, response.bookedAt());
        assertNull(response.cancelledAt());

        ArgumentCaptor<AppointmentHistory> captor = ArgumentCaptor.forClass(AppointmentHistory.class);
        verify(historyRepository).save(captor.capture());
        AppointmentHistory history = captor.getValue();
        assertNull(history.getFromStatus());
        assertEquals(AppointmentStatus.BOOKED, history.getToStatus());
        assertEquals("PATIENT:7", history.getChangedBy());
        assertEquals(NOW, history.getChangedAt());
        assertNull(history.getReason());
    }

    @Test
    void createCancelledOldAppointmentDoesNotBlockRebooking() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 0);
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(slot));
        // Only BOOKED/CHECKED_IN block; a cancelled-only history means exists=false.
        when(appointmentRepository.existsByPatientIdAndScheduleSlotIdAndStatusIn(
                eq(7L), eq(101L), eq(List.of(AppointmentStatus.BOOKED, AppointmentStatus.CHECKED_IN))))
                .thenReturn(false);

        AppointmentResponse response = service.createAppointment(7L, 101L);

        assertEquals(AppointmentStatus.BOOKED, response.status());
        assertEquals(1, slot.getReservedCount());
    }

    @Test
    void createWithUnknownSlotReturns404() {
        when(scheduleSlotRepository.findById(999L)).thenReturn(Optional.empty());

        NotFoundException ex = assertThrows(NotFoundException.class,
                () -> service.createAppointment(7L, 999L));
        assertEquals("SCHEDULE_SLOT_NOT_FOUND", ex.getErrorCode());
        verify(appointmentRepository, never()).save(any());
    }

    @Test
    void createWithClosedSlotReturns409NotBookable() {
        ScheduleSlot slot = new ScheduleSlot(activeDoctor(11L, activeDepartment(1L)),
                TODAY.plusDays(1), LocalTime.of(9, 0), LocalTime.of(9, 30),
                10, 0, ScheduleSlotStatus.CLOSED);
        ReflectionTestUtils.setField(slot, "id", 101L);
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(slot));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.createAppointment(7L, 101L));
        assertEquals("SCHEDULE_SLOT_NOT_BOOKABLE", ex.getErrorCode());
        assertEquals(0, slot.getReservedCount());
    }

    @Test
    void createWithInactiveDoctorReturns409NotBookable() {
        Doctor retired = doctor(11L, activeDepartment(1L), false);
        ScheduleSlot slot = futureSlot(101L, retired, 10, 0);
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(slot));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.createAppointment(7L, 101L));
        assertEquals("SCHEDULE_SLOT_NOT_BOOKABLE", ex.getErrorCode());
    }

    @Test
    void createWithInactiveDepartmentReturns409NotBookable() {
        Doctor doctor = doctor(11L, department(1L, false), true);
        ScheduleSlot slot = futureSlot(101L, doctor, 10, 0);
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(slot));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.createAppointment(7L, 101L));
        assertEquals("SCHEDULE_SLOT_NOT_BOOKABLE", ex.getErrorCode());
    }

    @Test
    void createWithPastOrExactlyNowSlotReturns409AlreadyStarted() {
        ScheduleSlot past = slotAt(101L, TODAY, LocalTime.of(9, 0));
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(past));
        assertEquals("SCHEDULE_SLOT_ALREADY_STARTED", assertThrows(ConflictException.class,
                () -> service.createAppointment(7L, 101L)).getErrorCode());

        ScheduleSlot exactlyNow = slotAt(102L, TODAY, LocalTime.of(11, 0));
        when(scheduleSlotRepository.findById(102L)).thenReturn(Optional.of(exactlyNow));
        assertEquals("SCHEDULE_SLOT_ALREADY_STARTED", assertThrows(ConflictException.class,
                () -> service.createAppointment(7L, 102L)).getErrorCode());
    }

    @Test
    void createWhenFullReturns409WithoutSideEffects() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 1, 1);
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(slot));
        when(appointmentRepository.existsByPatientIdAndScheduleSlotIdAndStatusIn(
                eq(7L), eq(101L), any())).thenReturn(false);

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.createAppointment(7L, 101L));
        assertEquals("SCHEDULE_SLOT_FULL", ex.getErrorCode());
        assertEquals(1, slot.getReservedCount());
        verify(appointmentRepository, never()).save(any());
        verify(historyRepository, never()).save(any());
    }

    @Test
    void createDuplicateReturns409AndReservesOnlyOnce() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        when(scheduleSlotRepository.findById(101L)).thenReturn(Optional.of(slot));
        when(appointmentRepository.existsByPatientIdAndScheduleSlotIdAndStatusIn(
                eq(7L), eq(101L), any())).thenReturn(true);

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.createAppointment(7L, 101L));
        assertEquals("DUPLICATE_APPOINTMENT", ex.getErrorCode());
        assertEquals(1, slot.getReservedCount());
        verify(appointmentRepository, never()).save(any());
        verify(historyRepository, never()).save(any());
    }

    @Test
    void createWithInvalidScheduleSlotIdReturns400() {
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.createAppointment(7L, null)).getErrorCode());
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.createAppointment(7L, 0L)).getErrorCode());
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.createAppointment(7L, -3L)).getErrorCode());
    }

    // ---------- cancel ----------

    @Test
    void cancelBookedReleasesSeatSetsCancelledAtAndWritesHistory() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 3);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.BOOKED);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        AppointmentResponse response = service.cancelAppointment(7L, 201L, " 臨時有事 ");

        assertEquals(AppointmentStatus.CANCELLED, response.status());
        assertEquals(NOW, response.cancelledAt());
        assertEquals(2, slot.getReservedCount());

        ArgumentCaptor<AppointmentHistory> captor = ArgumentCaptor.forClass(AppointmentHistory.class);
        verify(historyRepository).save(captor.capture());
        assertEquals(AppointmentStatus.BOOKED, captor.getValue().getFromStatus());
        assertEquals(AppointmentStatus.CANCELLED, captor.getValue().getToStatus());
        assertEquals("PATIENT:7", captor.getValue().getChangedBy());
        assertEquals("臨時有事", captor.getValue().getReason());
        assertEquals(NOW, captor.getValue().getChangedAt());
    }

    @Test
    void cancelWithBlankReasonStoresNull() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.BOOKED);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        service.cancelAppointment(7L, 201L, "   ");

        ArgumentCaptor<AppointmentHistory> captor = ArgumentCaptor.forClass(AppointmentHistory.class);
        verify(historyRepository).save(captor.capture());
        assertNull(captor.getValue().getReason());
    }

    @Test
    void repeatCancelReturns409AndNeverReleasesAgain() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 2);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.CANCELLED);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.cancelAppointment(7L, 201L, null));
        assertEquals("INVALID_APPOINTMENT_STATUS", ex.getErrorCode());
        assertEquals(2, slot.getReservedCount());
        verify(historyRepository, never()).save(any());
    }

    @Test
    void cancelCheckedInOrCompletedReturns409() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 2);
        Appointment checkedIn = appointment(201L, slot, 7L, AppointmentStatus.CHECKED_IN);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(checkedIn));
        assertEquals("INVALID_APPOINTMENT_STATUS", assertThrows(ConflictException.class,
                () -> service.cancelAppointment(7L, 201L, null)).getErrorCode());

        Appointment completed = appointment(202L, slot, 7L, AppointmentStatus.COMPLETED);
        when(appointmentRepository.findById(202L)).thenReturn(Optional.of(completed));
        assertEquals("INVALID_APPOINTMENT_STATUS", assertThrows(ConflictException.class,
                () -> service.cancelAppointment(7L, 202L, null)).getErrorCode());
        assertEquals(2, slot.getReservedCount());
    }

    @Test
    void cancelByAnotherPatientReturns403WithoutChanges() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.BOOKED);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        ForbiddenException ex = assertThrows(ForbiddenException.class,
                () -> service.cancelAppointment(8L, 201L, null));
        assertEquals("FORBIDDEN", ex.getErrorCode());
        assertEquals(AppointmentStatus.BOOKED, appointment.getStatus());
        assertEquals(1, slot.getReservedCount());
        verify(historyRepository, never()).save(any());
    }

    @Test
    void cancelUnknownAppointmentReturns404() {
        when(appointmentRepository.findById(999L)).thenReturn(Optional.empty());
        assertEquals("APPOINTMENT_NOT_FOUND", assertThrows(NotFoundException.class,
                () -> service.cancelAppointment(7L, 999L, null)).getErrorCode());
    }

    @Test
    void cancelWhenReservedCountAlreadyZeroKeepsZeroButCancels() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 0);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.BOOKED);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        AppointmentResponse response = service.cancelAppointment(7L, 201L, null);

        assertEquals(AppointmentStatus.CANCELLED, response.status());
        assertEquals(0, slot.getReservedCount());
        verify(historyRepository).save(any(AppointmentHistory.class));
    }

    @Test
    void reasonOver500CharsReturns400AndChangesNothing() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.BOOKED);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.cancelAppointment(7L, 201L, "a".repeat(501)));
        assertEquals("INVALID_PARAMETER", ex.getErrorCode());
        assertEquals(AppointmentStatus.BOOKED, appointment.getStatus());
        assertEquals(1, slot.getReservedCount());
    }

    // ---------- check-in ----------

    @Test
    void checkInBookedWritesReceptionistHistory() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.BOOKED);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        AppointmentResponse response = service.checkInAppointment(201L, " 已到 ");

        assertEquals(AppointmentStatus.CHECKED_IN, response.status());
        ArgumentCaptor<AppointmentHistory> captor = ArgumentCaptor.forClass(AppointmentHistory.class);
        verify(historyRepository).save(captor.capture());
        assertEquals(AppointmentStatus.BOOKED, captor.getValue().getFromStatus());
        assertEquals(AppointmentStatus.CHECKED_IN, captor.getValue().getToStatus());
        assertEquals("RECEPTIONIST", captor.getValue().getChangedBy());
        assertEquals("已到", captor.getValue().getReason());
    }

    @Test
    void checkInCancelledCheckedInOrCompletedReturns409() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        for (AppointmentStatus status : List.of(
                AppointmentStatus.CANCELLED, AppointmentStatus.CHECKED_IN, AppointmentStatus.COMPLETED)) {
            Appointment appointment = appointment(201L, slot, 7L, status);
            when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));
            assertEquals("INVALID_APPOINTMENT_STATUS", assertThrows(ConflictException.class,
                    () -> service.checkInAppointment(201L, null)).getErrorCode());
            assertEquals(status, appointment.getStatus());
        }
        verify(historyRepository, never()).save(any());
    }

    @Test
    void checkInUnknownAppointmentReturns404() {
        when(appointmentRepository.findById(999L)).thenReturn(Optional.empty());
        assertEquals("APPOINTMENT_NOT_FOUND", assertThrows(NotFoundException.class,
                () -> service.checkInAppointment(999L, null)).getErrorCode());
    }

    // ---------- complete ----------

    @Test
    void completeCheckedInWritesDoctorHistoryWithDoctorIdFromSlot() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        Appointment appointment = appointment(201L, slot, 7L, AppointmentStatus.CHECKED_IN);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));

        AppointmentResponse response = service.completeAppointment(201L, null);

        assertEquals(AppointmentStatus.COMPLETED, response.status());
        ArgumentCaptor<AppointmentHistory> captor = ArgumentCaptor.forClass(AppointmentHistory.class);
        verify(historyRepository).save(captor.capture());
        assertEquals(AppointmentStatus.CHECKED_IN, captor.getValue().getFromStatus());
        assertEquals(AppointmentStatus.COMPLETED, captor.getValue().getToStatus());
        assertEquals("DOCTOR:11", captor.getValue().getChangedBy());
    }

    @Test
    void completeBookedCancelledOrCompletedReturns409() {
        ScheduleSlot slot = futureSlot(101L, activeDoctor(11L, activeDepartment(1L)), 10, 1);
        for (AppointmentStatus status : List.of(
                AppointmentStatus.BOOKED, AppointmentStatus.CANCELLED, AppointmentStatus.COMPLETED)) {
            Appointment appointment = appointment(201L, slot, 7L, status);
            when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));
            assertEquals("INVALID_APPOINTMENT_STATUS", assertThrows(ConflictException.class,
                    () -> service.completeAppointment(201L, null)).getErrorCode());
            assertEquals(status, appointment.getStatus());
        }
        verify(historyRepository, never()).save(any());
    }

    @Test
    void completeUnknownAppointmentReturns404() {
        when(appointmentRepository.findById(999L)).thenReturn(Optional.empty());
        assertEquals("APPOINTMENT_NOT_FOUND", assertThrows(NotFoundException.class,
                () -> service.completeAppointment(999L, null)).getErrorCode());
    }

    // ---------- helpers ----------

    private Department activeDepartment(Long id) {
        return department(id, true);
    }

    private Department department(Long id, boolean active) {
        Department department = new Department("FAMILY", "家醫科", null, active);
        ReflectionTestUtils.setField(department, "id", id);
        return department;
    }

    private Doctor activeDoctor(Long id, Department department) {
        return doctor(id, department, true);
    }

    private Doctor doctor(Long id, Department department, boolean active) {
        Doctor doctor = new Doctor(department, "Dr. Lin", null, active);
        ReflectionTestUtils.setField(doctor, "id", id);
        return doctor;
    }

    private ScheduleSlot futureSlot(Long id, Doctor doctor, int capacity, int reserved) {
        return slotAt(id, TODAY.plusDays(1), LocalTime.of(9, 0), doctor, capacity, reserved,
                ScheduleSlotStatus.OPEN);
    }

    private ScheduleSlot slotAt(Long id, LocalDate date, LocalTime start) {
        return slotAt(id, date, start, activeDoctor(11L, activeDepartment(1L)), 10, 0,
                ScheduleSlotStatus.OPEN);
    }

    private ScheduleSlot slotAt(Long id, LocalDate date, LocalTime start, Doctor doctor,
                                int capacity, int reserved, ScheduleSlotStatus status) {
        ScheduleSlot slot = new ScheduleSlot(doctor, date, start, start.plusMinutes(30),
                capacity, reserved, status);
        ReflectionTestUtils.setField(slot, "id", id);
        return slot;
    }

    private Appointment appointment(Long id, ScheduleSlot slot, Long patientId, AppointmentStatus status) {
        Appointment appointment = new Appointment(slot, patientId, status,
                "家醫科", "Dr. Lin", slot.getSlotDate(), slot.getStartTime(), slot.getEndTime(),
                NOW.minusHours(1), null);
        ReflectionTestUtils.setField(appointment, "id", id);
        return appointment;
    }
}
