package com.clinic.appointment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.appointment.api.BadRequestException;
import com.clinic.appointment.api.NotFoundException;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.dto.DoctorResponse;
import com.clinic.appointment.dto.ScheduleSlotResponse;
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

/** Fixed clinic clock: 2026-12-30 11:00 Asia/Taipei, so "today"/"now" never depend on the runner's clock. */
class AppointmentQueryServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);
    private static final LocalTime NOW_TIME = LocalTime.of(11, 0);
    private static final Clock FIXED_CLOCK = Clock.fixed(
            LocalDateTime.of(TODAY, NOW_TIME).atZone(ZONE).toInstant(), ZONE);

    private DepartmentRepository departmentRepository;
    private DoctorRepository doctorRepository;
    private ScheduleSlotRepository scheduleSlotRepository;
    private AppointmentQueryService service;

    @BeforeEach
    void setUp() {
        departmentRepository = Mockito.mock(DepartmentRepository.class);
        doctorRepository = Mockito.mock(DoctorRepository.class);
        scheduleSlotRepository = Mockito.mock(ScheduleSlotRepository.class);
        service = new AppointmentQueryService(
                departmentRepository, doctorRepository, scheduleSlotRepository,
                Mockito.mock(AppointmentRepository.class), Mockito.mock(AppointmentHistoryRepository.class),
                FIXED_CLOCK);
    }

    @Test
    void listDepartmentsReturnsActiveDepartmentsInRepositoryOrder() {
        Department family = department(1L, "FAMILY", "家醫科", true);
        Department internal = department(2L, "IM", "內科", true);
        when(departmentRepository.findByActiveTrueOrderByIdAsc()).thenReturn(List.of(family, internal));

        var result = service.listDepartments();

        assertEquals(List.of("FAMILY", "IM"), result.stream().map(r -> r.code()).toList());
        assertEquals(List.of(1L, 2L), result.stream().map(r -> r.id()).toList());
    }

    @Test
    void listDoctorsWithoutDepartmentReturnsActiveDoctorsOfActiveDepartments() {
        Doctor doctor = doctor(11L, "Dr. Wang", department(2L, "IM", "內科", true), true);
        when(doctorRepository.findByActiveTrueAndDepartmentActiveTrueOrderByIdAsc()).thenReturn(List.of(doctor));

        List<DoctorResponse> result = service.listDoctors(null);

        assertEquals(1, result.size());
        assertEquals(2L, result.get(0).departmentId());
        assertEquals("IM", result.get(0).departmentCode());
    }

    @Test
    void listDoctorsWithExistingActiveDepartmentFiltersByDepartment() {
        when(departmentRepository.findById(2L))
                .thenReturn(Optional.of(department(2L, "IM", "內科", true)));
        when(doctorRepository.findByDepartmentIdAndDepartmentActiveTrueAndActiveTrueOrderByIdAsc(2L))
                .thenReturn(List.of());

        List<DoctorResponse> result = service.listDoctors(2L);

        assertEquals(0, result.size());
    }

    @Test
    void listDoctorsWithUnknownDepartmentThrows404() {
        when(departmentRepository.findById(999L)).thenReturn(Optional.empty());

        NotFoundException ex = assertThrows(NotFoundException.class, () -> service.listDoctors(999L));

        assertEquals("DEPARTMENT_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void listDoctorsWithInactiveDepartmentThrows404() {
        when(departmentRepository.findById(3L))
                .thenReturn(Optional.of(department(3L, "OLD", "停用科別", false)));

        NotFoundException ex = assertThrows(NotFoundException.class, () -> service.listDoctors(3L));

        assertEquals("DEPARTMENT_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void listScheduleSlotsDefaultsToOpenAfterNowWithDefaultSortAndPaging() {
        when(scheduleSlotRepository.searchOpenSlots(
                eq(ScheduleSlotStatus.OPEN), isNull(), isNull(), isNull(), eq(TODAY), eq(NOW_TIME), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        Page<ScheduleSlotResponse> result = service.listScheduleSlots(null, null, null, 0, 20, null);

        assertEquals(0, result.getTotalElements());
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(scheduleSlotRepository).searchOpenSlots(
                eq(ScheduleSlotStatus.OPEN), isNull(), isNull(), isNull(), eq(TODAY), eq(NOW_TIME), captor.capture());
        assertEquals(List.of("slotDate", "startTime", "id"),
                captor.getValue().getSort().stream().map(Sort.Order::getProperty).toList());
        assertEquals(0, captor.getValue().getPageNumber());
        assertEquals(20, captor.getValue().getPageSize());
    }

    @Test
    void listScheduleSlotsWithExactFutureDateUsesThatDate() {
        LocalDate date = TODAY.plusDays(3);
        when(departmentRepository.findById(1L)).thenReturn(Optional.of(department(1L, "FAMILY", "家醫科", true)));
        when(doctorRepository.findById(11L))
                .thenReturn(Optional.of(doctor(11L, "Dr. Lin", department(1L, "FAMILY", "家醫科", true), true)));
        when(scheduleSlotRepository.searchOpenSlots(
                eq(ScheduleSlotStatus.OPEN), eq(1L), eq(11L), eq(date), eq(TODAY), eq(NOW_TIME), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        service.listScheduleSlots(1L, 11L, date, 0, 20, null);

        verify(scheduleSlotRepository).searchOpenSlots(
                eq(ScheduleSlotStatus.OPEN), eq(1L), eq(11L), eq(date), eq(TODAY), eq(NOW_TIME), any(Pageable.class));
    }

    @Test
    void listScheduleSlotsWithPastDateReturnsEmptyWithoutQuerying() {
        Page<ScheduleSlotResponse> result = service.listScheduleSlots(null, null, TODAY.minusDays(1), 0, 20, null);

        assertEquals(0, result.getTotalElements());
        assertEquals(0, result.getTotalPages());
        assertTrue(result.getContent().isEmpty());
        verify(scheduleSlotRepository, never())
                .searchOpenSlots(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void listScheduleSlotsWithUnknownDepartmentReturns404() {
        when(departmentRepository.findById(999L)).thenReturn(Optional.empty());

        NotFoundException ex = assertThrows(NotFoundException.class,
                () -> service.listScheduleSlots(999L, null, null, 0, 20, null));

        assertEquals("DEPARTMENT_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void listScheduleSlotsWithInactiveDepartmentReturns404() {
        when(departmentRepository.findById(3L))
                .thenReturn(Optional.of(department(3L, "OLD", "停用科別", false)));

        NotFoundException ex = assertThrows(NotFoundException.class,
                () -> service.listScheduleSlots(3L, null, null, 0, 20, null));

        assertEquals("DEPARTMENT_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void listScheduleSlotsWithUnknownDoctorReturns404() {
        when(doctorRepository.findById(999L)).thenReturn(Optional.empty());

        NotFoundException ex = assertThrows(NotFoundException.class,
                () -> service.listScheduleSlots(null, 999L, null, 0, 20, null));

        assertEquals("DOCTOR_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void listScheduleSlotsWithInactiveDoctorReturns404() {
        when(doctorRepository.findById(12L))
                .thenReturn(Optional.of(doctor(12L, "Dr. Retired", department(1L, "FAMILY", "家醫科", true), false)));

        NotFoundException ex = assertThrows(NotFoundException.class,
                () -> service.listScheduleSlots(null, 12L, null, 0, 20, null));

        assertEquals("DOCTOR_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void listScheduleSlotsWithMismatchedDoctorAndDepartmentReturnsEmptyPage() {
        // Real filtering by the repository query is covered in the @DataJpaTest;
        // here the service must pass both filters through and return the empty page.
        when(departmentRepository.findById(1L)).thenReturn(Optional.of(department(1L, "FAMILY", "家醫科", true)));
        when(doctorRepository.findById(11L))
                .thenReturn(Optional.of(doctor(11L, "Dr. Lin", department(1L, "FAMILY", "家醫科", true), true)));
        when(scheduleSlotRepository.searchOpenSlots(
                eq(ScheduleSlotStatus.OPEN), eq(1L), eq(11L), isNull(), eq(TODAY), eq(NOW_TIME), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        Page<ScheduleSlotResponse> result = service.listScheduleSlots(1L, 11L, null, 0, 20, null);

        assertEquals(0, result.getTotalElements());
        assertTrue(result.getContent().isEmpty());
    }

    @Test
    void remainingCountIsCapacityMinusReserved() {
        ScheduleSlot slot = slot(101L, doctor(11L, "Dr. Lin", department(1L, "FAMILY", "家醫科", true), true),
                TODAY.plusDays(1), LocalTime.of(9, 0), 1, 0);

        ScheduleSlotResponse response = toResponseForTest(slot);

        assertEquals(1, response.remainingCount());
    }

    @Test
    void remainingCountNeverNegativeWhenDataIsAnomalous() {
        ScheduleSlot slot = slot(102L, doctor(11L, "Dr. Lin", department(1L, "FAMILY", "家醫科", true), true),
                TODAY.plusDays(1), LocalTime.of(9, 0), 10, 12);

        ScheduleSlotResponse response = toResponseForTest(slot);

        assertEquals(10, response.capacity());
        assertEquals(12, response.reservedCount());
        assertEquals(0, response.remainingCount());
    }

    @Test
    void getScheduleSlotReturnsResponseWithDepartmentAndDoctor() {
        ScheduleSlot slot = slot(103L, doctor(11L, "Dr. Lin", department(1L, "FAMILY", "家醫科", true), true),
                TODAY.plusDays(2), LocalTime.of(10, 0), 10, 3);
        when(scheduleSlotRepository.findById(103L)).thenReturn(Optional.of(slot));

        ScheduleSlotResponse response = service.getScheduleSlot(103L);

        assertEquals(1L, response.departmentId());
        assertEquals("FAMILY", response.departmentCode());
        assertEquals("家醫科", response.departmentName());
        assertEquals(11L, response.doctorId());
        assertEquals("Dr. Lin", response.doctorName());
        assertEquals(7, response.remainingCount());
        assertEquals(ScheduleSlotStatus.OPEN, response.status());
    }

    @Test
    void getScheduleSlotStillReturnsPastClosedSlotDetail() {
        ScheduleSlot closed = new ScheduleSlot(
                doctor(11L, "Dr. Lin", department(1L, "FAMILY", "家醫科", true), true),
                TODAY.minusDays(1), LocalTime.of(9, 0), LocalTime.of(9, 30),
                10, 10, ScheduleSlotStatus.CLOSED);
        ReflectionTestUtils.setField(closed, "id", 104L);
        when(scheduleSlotRepository.findById(104L)).thenReturn(Optional.of(closed));

        ScheduleSlotResponse response = service.getScheduleSlot(104L);

        assertEquals(ScheduleSlotStatus.CLOSED, response.status());
        assertEquals(0, response.remainingCount());
    }

    @Test
    void getScheduleSlotWithUnknownIdReturns404() {
        when(scheduleSlotRepository.findById(999L)).thenReturn(Optional.empty());

        NotFoundException ex = assertThrows(NotFoundException.class, () -> service.getScheduleSlot(999L));

        assertEquals("SCHEDULE_SLOT_NOT_FOUND", ex.getErrorCode());
    }

    @Test
    void invalidPagingParametersReturn400() {
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.listScheduleSlots(null, null, null, -1, 20, null)).getErrorCode());
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.listScheduleSlots(null, null, null, 0, 0, null)).getErrorCode());
        assertEquals("INVALID_PARAMETER", assertThrows(BadRequestException.class,
                () -> service.listScheduleSlots(null, null, null, 0, 101, null)).getErrorCode());
    }

    @Test
    void unsupportedSortFieldReturns400ButWhitelistedSortIsAccepted() {
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.listScheduleSlots(null, null, null, 0, 20, "doctorName"));
        assertEquals("INVALID_SORT", ex.getErrorCode());

        assertEquals("INVALID_SORT", assertThrows(BadRequestException.class,
                () -> service.listScheduleSlots(null, null, null, 0, 20, "slotDate; DROP TABLE"))
                .getErrorCode());

        when(scheduleSlotRepository.searchOpenSlots(
                eq(ScheduleSlotStatus.OPEN), isNull(), isNull(), isNull(), eq(TODAY), eq(NOW_TIME), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        service.listScheduleSlots(null, null, null, 0, 20, "startTime,desc");

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(scheduleSlotRepository).searchOpenSlots(
                eq(ScheduleSlotStatus.OPEN), isNull(), isNull(), isNull(), eq(TODAY), eq(NOW_TIME), captor.capture());
        var orders = captor.getValue().getSort().stream().toList();
        assertEquals("startTime", orders.get(0).getProperty());
        assertEquals(Sort.Direction.DESC, orders.get(0).getDirection());
        assertEquals("id", orders.get(1).getProperty());
    }

    // Small test-only helper so repository-less tests can exercise slot mapping.
    private ScheduleSlotResponse toResponseForTest(ScheduleSlot slot) {
        when(scheduleSlotRepository.findById(slot.getId())).thenReturn(Optional.of(slot));
        return service.getScheduleSlot(slot.getId());
    }

    private Department department(Long id, String code, String name, boolean active) {
        Department department = new Department(code, name, null, active);
        ReflectionTestUtils.setField(department, "id", id);
        return department;
    }

    private Doctor doctor(Long id, String name, Department department, boolean active) {
        Doctor doctor = new Doctor(department, name, null, active);
        ReflectionTestUtils.setField(doctor, "id", id);
        return doctor;
    }

    private ScheduleSlot slot(Long id, Doctor doctor, LocalDate date, LocalTime start, int capacity, int reserved) {
        ScheduleSlot slot = new ScheduleSlot(doctor, date, start, start.plusMinutes(30),
                capacity, reserved, ScheduleSlotStatus.OPEN);
        ReflectionTestUtils.setField(slot, "id", id);
        return slot;
    }
}
