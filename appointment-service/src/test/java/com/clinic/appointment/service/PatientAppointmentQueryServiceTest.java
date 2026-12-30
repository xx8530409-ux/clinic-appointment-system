package com.clinic.appointment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.ForbiddenException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.Appointment;
import com.clinic.appointment.domain.AppointmentHistory;
import com.clinic.appointment.domain.AppointmentStatus;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.AppointmentHistoryResponse;
import com.clinic.appointment.dto.AppointmentResponse;
import com.clinic.appointment.repository.AppointmentHistoryRepository;
import com.clinic.appointment.repository.AppointmentRepository;
import com.clinic.appointment.repository.DepartmentRepository;
import com.clinic.appointment.repository.DoctorRepository;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

/** Patient appointment queries (stage 3B): own-list filtering/paging/sort, single 403/404, history order. */
class PatientAppointmentQueryServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    private static final Clock FIXED_CLOCK = Clock.fixed(
            LocalDateTime.of(2026, 12, 30, 11, 0).atZone(ZONE).toInstant(), ZONE);

    private AppointmentRepository appointmentRepository;
    private AppointmentHistoryRepository historyRepository;
    private AppointmentQueryService service;

    @BeforeEach
    void setUp() {
        appointmentRepository = Mockito.mock(AppointmentRepository.class);
        historyRepository = Mockito.mock(AppointmentHistoryRepository.class);
        service = new AppointmentQueryService(
                Mockito.mock(DepartmentRepository.class),
                Mockito.mock(DoctorRepository.class),
                Mockito.mock(ScheduleSlotRepository.class),
                appointmentRepository, historyRepository, FIXED_CLOCK);
    }

    @Test
    void listMyAppointmentsDefaultsToSlotDateStartTimeIdSortAndOwnRowsOnly() {
        Appointment mine = appointment(201L, 7L, AppointmentStatus.BOOKED);
        when(appointmentRepository.findByPatientId(eq(7L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(mine), PageRequest.of(0, 20), 1));

        Page<AppointmentResponse> result = service.listMyAppointments(7L, null, 0, 20, null);

        assertEquals(1, result.getTotalElements());
        assertEquals(201L, result.getContent().get(0).id());
        assertEquals(101L, result.getContent().get(0).scheduleSlotId());
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(appointmentRepository).findByPatientId(eq(7L), captor.capture());
        assertEquals(List.of("slotDateSnapshot", "startTimeSnapshot", "id"),
                captor.getValue().getSort().stream().map(Sort.Order::getProperty).toList());
        verify(appointmentRepository, never()).findByPatientIdAndStatus(any(), any(), any());
    }

    @Test
    void listMyAppointmentsWithStatusUsesStatusQuery() {
        Appointment mine = appointment(201L, 7L, AppointmentStatus.CHECKED_IN);
        when(appointmentRepository.findByPatientIdAndStatus(
                eq(7L), eq(AppointmentStatus.CHECKED_IN), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(mine), PageRequest.of(0, 20), 1));

        Page<AppointmentResponse> result = service.listMyAppointments(7L, "CHECKED_IN", 0, 20, "bookedAt,desc");

        assertEquals(AppointmentStatus.CHECKED_IN, result.getContent().get(0).status());
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(appointmentRepository).findByPatientIdAndStatus(eq(7L), eq(AppointmentStatus.CHECKED_IN), captor.capture());
        var orders = captor.getValue().getSort().stream().toList();
        assertEquals("bookedAt", orders.get(0).getProperty());
        assertEquals(Sort.Direction.DESC, orders.get(0).getDirection());
        assertEquals("id", orders.get(1).getProperty());
    }

    @Test
    void listMyAppointmentsEmptyIsEmptyPage() {
        when(appointmentRepository.findByPatientId(eq(7L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        Page<AppointmentResponse> result = service.listMyAppointments(7L, null, 0, 20, null);

        assertEquals(0, result.getTotalElements());
        assertTrue(result.getContent().isEmpty());
    }

    @Test
    void listMyAppointmentsInvalidStatusReturns400() {
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.listMyAppointments(7L, "FOO", 0, 20, null));
        assertEquals("INVALID_PARAMETER", ex.getErrorCode());
        verify(appointmentRepository, never()).findByPatientId(any(), any());
    }

    @Test
    void listMyAppointmentsInvalidPagingReturns400() {
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.listMyAppointments(7L, null, -1, 20, null)).getErrorCode());
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.listMyAppointments(7L, null, 0, 0, null)).getErrorCode());
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.listMyAppointments(7L, null, 0, 101, null)).getErrorCode());
    }

    @Test
    void listMyAppointmentsUnsupportedSortReturns400InvalidSort() {
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.listMyAppointments(7L, null, 0, 20, "patientId"));
        assertEquals("INVALID_SORT", ex.getErrorCode());
        assertEquals("INVALID_SORT", assertThrows(BadRequestException.class,
                () -> service.listMyAppointments(7L, null, 0, 20, "bookedAt,sideways")).getErrorCode());
    }

    @Test
    void getMyAppointmentOwnerSucceeds() {
        when(appointmentRepository.findById(201L))
                .thenReturn(Optional.of(appointment(201L, 7L, AppointmentStatus.BOOKED)));

        AppointmentResponse response = service.getMyAppointment(7L, 201L);

        assertEquals(201L, response.id());
        assertEquals(7L, response.patientId());
    }

    @Test
    void getMyAppointmentOfAnotherPatientReturns403() {
        when(appointmentRepository.findById(201L))
                .thenReturn(Optional.of(appointment(201L, 7L, AppointmentStatus.BOOKED)));

        ForbiddenException ex = assertThrows(ForbiddenException.class,
                () -> service.getMyAppointment(8L, 201L));
        assertEquals("FORBIDDEN", ex.getErrorCode());
    }

    @Test
    void getMyAppointmentMissingReturns404() {
        when(appointmentRepository.findById(999L)).thenReturn(Optional.empty());
        assertEquals("APPOINTMENT_NOT_FOUND", assertThrows(NotFoundException.class,
                () -> service.getMyAppointment(7L, 999L)).getErrorCode());
    }

    @Test
    void listHistoryReturnsRowsOldestFirstWithMappedFields() {
        Appointment appointment = appointment(201L, 7L, AppointmentStatus.CHECKED_IN);
        when(appointmentRepository.findById(201L)).thenReturn(Optional.of(appointment));
        AppointmentHistory booked = history(301L, appointment, null, AppointmentStatus.BOOKED,
                "PATIENT:7", null, LocalDateTime.of(2026, 12, 30, 10, 0));
        AppointmentHistory checkedIn = history(302L, appointment, AppointmentStatus.BOOKED,
                AppointmentStatus.CHECKED_IN, "RECEPTIONIST", null, LocalDateTime.of(2026, 12, 31, 9, 5));
        when(historyRepository.findByAppointmentIdOrderByChangedAtAscIdAsc(201L))
                .thenReturn(List.of(booked, checkedIn));

        List<AppointmentHistoryResponse> result = service.listMyAppointmentHistory(7L, 201L);

        assertEquals(2, result.size());
        assertEquals(AppointmentStatus.BOOKED, result.get(0).toStatus());
        assertEquals(201L, result.get(0).appointmentId());
        assertEquals(AppointmentStatus.CHECKED_IN, result.get(1).toStatus());
        assertEquals("RECEPTIONIST", result.get(1).changedBy());
        verify(historyRepository).findByAppointmentIdOrderByChangedAtAscIdAsc(201L);
    }

    @Test
    void listHistoryOfAnotherPatientReturns403AndMissingReturns404() {
        when(appointmentRepository.findById(201L))
                .thenReturn(Optional.of(appointment(201L, 7L, AppointmentStatus.BOOKED)));
        assertEquals("FORBIDDEN", assertThrows(ForbiddenException.class,
                () -> service.listMyAppointmentHistory(8L, 201L)).getErrorCode());

        when(appointmentRepository.findById(999L)).thenReturn(Optional.empty());
        assertEquals("APPOINTMENT_NOT_FOUND", assertThrows(NotFoundException.class,
                () -> service.listMyAppointmentHistory(7L, 999L)).getErrorCode());
    }

    private Appointment appointment(Long id, Long patientId, AppointmentStatus status) {
        Department department = new Department("FAMILY", "家醫科", null, true);
        ReflectionTestUtils.setField(department, "id", 1L);
        Doctor doctor = new Doctor(department, "Dr. Lin", null, true);
        ReflectionTestUtils.setField(doctor, "id", 11L);
        ScheduleSlot slot = new ScheduleSlot(doctor, LocalDate.of(2026, 12, 31),
                LocalTime.of(9, 0), LocalTime.of(9, 30), 10, 1, ScheduleSlotStatus.OPEN);
        ReflectionTestUtils.setField(slot, "id", 101L);
        Appointment appointment = new Appointment(slot, patientId, status,
                "家醫科", "Dr. Lin", slot.getSlotDate(), slot.getStartTime(), slot.getEndTime(),
                LocalDateTime.of(2026, 12, 30, 10, 0), null);
        ReflectionTestUtils.setField(appointment, "id", id);
        return appointment;
    }

    private AppointmentHistory history(Long id, Appointment appointment, AppointmentStatus from,
                                       AppointmentStatus to, String changedBy, String reason,
                                       LocalDateTime changedAt) {
        AppointmentHistory history = new AppointmentHistory(appointment, from, to, changedBy, reason, changedAt);
        ReflectionTestUtils.setField(history, "id", id);
        return history;
    }
}
