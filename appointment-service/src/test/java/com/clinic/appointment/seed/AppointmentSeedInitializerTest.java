package com.clinic.appointment.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.repository.DepartmentRepository;
import com.clinic.appointment.repository.DoctorRepository;
import com.clinic.appointment.repository.ScheduleSlotRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

/** Fixed clinic clock (2026-12-30 11:00 Asia/Taipei) so seed dates never depend on the runner's real time. */
@DataJpaTest
@ActiveProfiles("test")
class AppointmentSeedInitializerTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 30, 11, 0);
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);

    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    private DoctorRepository doctorRepository;
    @Autowired
    private ScheduleSlotRepository scheduleSlotRepository;

    @Test
    void seedingTwiceDoesNotDuplicateDepartmentsDoctorsOrSlots() {
        AppointmentSeedInitializer initializer = newInitializer();

        initializer.seed();
        long departmentsAfterFirstRun = departmentRepository.count();
        long doctorsAfterFirstRun = doctorRepository.count();
        long slotsAfterFirstRun = scheduleSlotRepository.count();
        initializer.seed();

        assertEquals(3, departmentsAfterFirstRun);
        assertEquals(3, doctorsAfterFirstRun);
        assertEquals(10, slotsAfterFirstRun);
        assertEquals(departmentsAfterFirstRun, departmentRepository.count());
        assertEquals(doctorsAfterFirstRun, doctorRepository.count());
        assertEquals(10, scheduleSlotRepository.count());

        Set<String> codes = departmentRepository.findByActiveTrue().stream()
                .map(Department::getCode).collect(Collectors.toSet());
        assertEquals(Set.of("FAMILY", "IM", "DERM"), codes);

        assertTrue(scheduleSlotRepository.findAll().stream().allMatch(slot ->
                slot.getStatus() == ScheduleSlotStatus.OPEN
                        && slot.getReservedCount() == 0
                        && startsAfter(slot, NOW)));
        assertTrue(scheduleSlotRepository.findAll().stream()
                .anyMatch(slot -> slot.getCapacity() == 1));
    }

    @Test
    void seedingSkipsSlotBatchWhenFutureOpenSlotAlreadyExists() {
        Doctor existingDoctor = saveDemoDoctor();
        scheduleSlotRepository.saveAndFlush(new ScheduleSlot(existingDoctor,
                NOW.toLocalDate().plusDays(2), LocalTime.of(9, 0), LocalTime.of(9, 30),
                10, 0, ScheduleSlotStatus.OPEN));

        newInitializer().seed();

        // Departments/doctors are still seeded idempotently, but no new slots are added.
        assertEquals(3, departmentRepository.count());
        assertEquals(3, doctorRepository.count());
        assertEquals(1, scheduleSlotRepository.count());
    }

    @Test
    void seedingCreatesTenFutureOpenSlotsWhenOnlyPastOrClosedSlotsExist() {
        Doctor existingDoctor = saveDemoDoctor();
        scheduleSlotRepository.saveAndFlush(new ScheduleSlot(existingDoctor,
                NOW.toLocalDate().minusDays(1), LocalTime.of(9, 0), LocalTime.of(9, 30),
                10, 0, ScheduleSlotStatus.OPEN));
        scheduleSlotRepository.saveAndFlush(new ScheduleSlot(existingDoctor,
                NOW.toLocalDate(), LocalTime.of(9, 0), LocalTime.of(9, 30),
                10, 0, ScheduleSlotStatus.CLOSED));

        newInitializer().seed();

        long futureOpen = scheduleSlotRepository.findAll().stream()
                .filter(slot -> slot.getStatus() == ScheduleSlotStatus.OPEN && startsAfter(slot, NOW))
                .count();
        assertEquals(10, futureOpen);
        assertEquals(12, scheduleSlotRepository.count());
        assertTrue(scheduleSlotRepository.findAll().stream()
                .filter(slot -> startsAfter(slot, NOW))
                .allMatch(slot -> slot.getStatus() == ScheduleSlotStatus.OPEN
                        && slot.getReservedCount() == 0));
    }

    private AppointmentSeedInitializer newInitializer() {
        return new AppointmentSeedInitializer(
                departmentRepository, doctorRepository, scheduleSlotRepository, FIXED_CLOCK);
    }

    private Doctor saveDemoDoctor() {
        Department department = departmentRepository.saveAndFlush(
                new Department("FAMILY", "家醫科", null, true));
        return doctorRepository.saveAndFlush(new Doctor(department, "Demo Dr. Lin", null, true));
    }

    private boolean startsAfter(ScheduleSlot slot, LocalDateTime now) {
        return slot.getSlotDate().isAfter(now.toLocalDate())
                || (slot.getSlotDate().equals(now.toLocalDate()) && slot.getStartTime().isAfter(now.toLocalTime()));
    }
}
