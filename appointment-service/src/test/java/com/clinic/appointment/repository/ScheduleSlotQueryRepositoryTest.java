package com.clinic.appointment.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Covers the stage-3A query repository methods against H2 with an explicit
 * "now" (2027-01-05 11:00), so results never depend on the runner's clock:
 * OPEN-only, active doctor/department only, start strictly after now
 * (today later slots in, today earlier slots out), department/doctor/date
 * combinations, mismatch, and paging totals.
 */
@DataJpaTest
@ActiveProfiles("test")
class ScheduleSlotQueryRepositoryTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 5);
    private static final LocalTime NOW = LocalTime.of(11, 0);

    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    private DoctorRepository doctorRepository;
    @Autowired
    private ScheduleSlotRepository scheduleSlotRepository;

    private Department family;
    private Department dermatology;
    private Doctor familyDoctor;
    private Doctor dermDoctor;

    @BeforeEach
    void setUp() {
        family = departmentRepository.saveAndFlush(new Department("FAMILY", "家醫科", null, true));
        dermatology = departmentRepository.saveAndFlush(new Department("DERM", "皮膚科", null, true));
        Department inactiveDept = departmentRepository.saveAndFlush(new Department("OLD", "停用科別", null, false));

        familyDoctor = doctorRepository.saveAndFlush(new Doctor(family, "Dr. Lin", null, true));
        Doctor retiredDoctor = doctorRepository.saveAndFlush(new Doctor(family, "Dr. Retired", null, false));
        dermDoctor = doctorRepository.saveAndFlush(new Doctor(dermatology, "Dr. Chen", null, true));
        Doctor inactiveDeptDoctor = doctorRepository.saveAndFlush(new Doctor(inactiveDept, "Dr. OldDept", null, true));

        // Today earlier than NOW (11:00): excluded. Today later: included.
        scheduleSlotRepository.saveAndFlush(slot(familyDoctor, TODAY, LocalTime.of(9, 0), 10, 0, ScheduleSlotStatus.OPEN));
        scheduleSlotRepository.saveAndFlush(slot(familyDoctor, TODAY, LocalTime.of(14, 0), 10, 0, ScheduleSlotStatus.OPEN));
        // Today later but CLOSED: excluded.
        scheduleSlotRepository.saveAndFlush(slot(familyDoctor, TODAY, LocalTime.of(15, 0), 10, 0, ScheduleSlotStatus.CLOSED));
        // Yesterday OPEN: excluded.
        scheduleSlotRepository.saveAndFlush(slot(familyDoctor, TODAY.minusDays(1), LocalTime.of(9, 0), 10, 0, ScheduleSlotStatus.OPEN));
        // Tomorrow slots: inactive doctor / inactive department excluded, active included.
        scheduleSlotRepository.saveAndFlush(slot(retiredDoctor, TODAY.plusDays(1), LocalTime.of(9, 0), 10, 0, ScheduleSlotStatus.OPEN));
        scheduleSlotRepository.saveAndFlush(slot(inactiveDeptDoctor, TODAY.plusDays(1), LocalTime.of(10, 0), 10, 0, ScheduleSlotStatus.OPEN));
        scheduleSlotRepository.saveAndFlush(slot(dermDoctor, TODAY.plusDays(1), LocalTime.of(9, 0), 5, 0, ScheduleSlotStatus.OPEN));
        // Day after tomorrow, active: included.
        scheduleSlotRepository.saveAndFlush(slot(familyDoctor, TODAY.plusDays(2), LocalTime.of(11, 0), 1, 0, ScheduleSlotStatus.OPEN));
    }

    @Test
    void searchOpenSlotsDefaultsToStrictlyAfterNowOpenActiveOnly() {
        Page<ScheduleSlot> page = scheduleSlotRepository.searchOpenSlots(
                ScheduleSlotStatus.OPEN, null, null, null, TODAY, NOW,
                PageRequest.of(0, 20, Sort.by(Sort.Order.asc("slotDate"), Sort.Order.asc("startTime"), Sort.Order.asc("id"))));

        assertEquals(3, page.getTotalElements());
        assertEquals(List.of(TODAY, TODAY.plusDays(1), TODAY.plusDays(2)),
                page.getContent().stream().map(ScheduleSlot::getSlotDate).toList());
        assertEquals(LocalTime.of(14, 0), page.getContent().get(0).getStartTime());
        assertEquals("Dr. Lin", page.getContent().get(0).getDoctor().getName());
        assertEquals("家醫科", page.getContent().get(0).getDoctor().getDepartment().getName());
        assertEquals("皮膚科", page.getContent().get(1).getDoctor().getDepartment().getName());
    }

    @Test
    void searchOpenSlotsTodayExactDateOnlyReturnsLaterTodaySlots() {
        Page<ScheduleSlot> page = scheduleSlotRepository.searchOpenSlots(
                ScheduleSlotStatus.OPEN, null, null, TODAY, TODAY, NOW, PageRequest.of(0, 20));

        assertEquals(1, page.getTotalElements());
        assertEquals(LocalTime.of(14, 0), page.getContent().get(0).getStartTime());
    }

    @Test
    void searchOpenSlotsFiltersByDepartmentDoctorAndTotalsMatchContent() {
        Page<ScheduleSlot> byDepartment = scheduleSlotRepository.searchOpenSlots(
                ScheduleSlotStatus.OPEN, family.getId(), null, null, TODAY, NOW, PageRequest.of(0, 1));
        assertEquals(2, byDepartment.getTotalElements());
        assertEquals(2, byDepartment.getTotalPages());
        assertEquals(1, byDepartment.getContent().size());

        Page<ScheduleSlot> byDoctor = scheduleSlotRepository.searchOpenSlots(
                ScheduleSlotStatus.OPEN, null, dermDoctor.getId(), null, TODAY, NOW, PageRequest.of(0, 20));
        assertEquals(1, byDoctor.getTotalElements());
        assertEquals("皮膚科", byDoctor.getContent().get(0).getDoctor().getDepartment().getName());

        Page<ScheduleSlot> byExactFutureDate = scheduleSlotRepository.searchOpenSlots(
                ScheduleSlotStatus.OPEN, null, null, TODAY.plusDays(2), TODAY, NOW, PageRequest.of(0, 20));
        assertEquals(1, byExactFutureDate.getTotalElements());
        assertEquals(1, byExactFutureDate.getContent().get(0).getCapacity());
    }

    @Test
    void searchOpenSlotsWithMismatchedDoctorAndDepartmentIsEmpty() {
        Page<ScheduleSlot> page = scheduleSlotRepository.searchOpenSlots(
                ScheduleSlotStatus.OPEN, dermatology.getId(), familyDoctor.getId(), null, TODAY, NOW, PageRequest.of(0, 20));

        assertEquals(0, page.getTotalElements());
    }

    @Test
    void activeDepartmentsAndDoctorsAreActiveOnlyAndIdOrdered() {
        List<Department> departments = departmentRepository.findByActiveTrueOrderByIdAsc();
        assertEquals(List.of("FAMILY", "DERM"), departments.stream().map(Department::getCode).toList());

        // Excludes the inactive doctor and the doctor of the inactive department.
        List<Doctor> allActive = doctorRepository.findByActiveTrueAndDepartmentActiveTrueOrderByIdAsc();
        assertEquals(List.of("Dr. Lin", "Dr. Chen"), allActive.stream().map(Doctor::getName).toList());
        assertEquals("家醫科", allActive.get(0).getDepartment().getName());

        List<Doctor> familyActive = doctorRepository
                .findByDepartmentIdAndDepartmentActiveTrueAndActiveTrueOrderByIdAsc(family.getId());
        assertEquals(List.of("Dr. Lin"), familyActive.stream().map(Doctor::getName).toList());
    }

    @Test
    void countFutureOpenSlotsOnlyCountsStartsAfterNow() {
        long count = scheduleSlotRepository.countFutureOpenSlots(ScheduleSlotStatus.OPEN, TODAY, NOW);

        // Open after-now regardless of doctor/dept active flags (seed guard is slot-based):
        // today 14:00, tomorrow x3, day+2 = 5. (CLOSED today 15:00 and past/today-early excluded.)
        assertEquals(5, count);
    }

    private ScheduleSlot slot(Doctor doctor, LocalDate date, LocalTime start, int capacity, int reserved,
                              ScheduleSlotStatus status) {
        return new ScheduleSlot(doctor, date, start, start.plusMinutes(30), capacity, reserved, status);
    }
}
