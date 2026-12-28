package com.clinic.appointment.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import com.clinic.appointment.repository.DepartmentRepository;
import com.clinic.appointment.repository.DoctorRepository;
import com.clinic.appointment.repository.ScheduleSlotRepository;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class AppointmentSeedInitializerTest {

    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    private DoctorRepository doctorRepository;
    @Autowired
    private ScheduleSlotRepository scheduleSlotRepository;

    @Test
    void seedingTwiceDoesNotDuplicateDepartmentsDoctorsOrSlots() {
        AppointmentSeedInitializer initializer = new AppointmentSeedInitializer(
                departmentRepository, doctorRepository, scheduleSlotRepository);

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
        assertEquals(slotsAfterFirstRun, scheduleSlotRepository.count());

        Set<String> codes = departmentRepository.findByActiveTrue().stream()
                .map(Department::getCode).collect(Collectors.toSet());
        assertEquals(Set.of("FAMILY", "IM", "DERM"), codes);

        LocalDate today = LocalDate.now();
        assertTrue(scheduleSlotRepository.findAll().stream().allMatch(slot ->
                slot.getStatus() == ScheduleSlotStatus.OPEN
                        && slot.getReservedCount() == 0
                        && slot.getSlotDate().isAfter(today)
                        && !slot.getSlotDate().isAfter(today.plusDays(7))));
        assertTrue(scheduleSlotRepository.findAll().stream()
                .anyMatch(slot -> slot.getCapacity() == 1));
    }
}
