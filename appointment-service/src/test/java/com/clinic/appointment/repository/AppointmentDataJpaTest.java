package com.clinic.appointment.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.clinic.appointment.domain.Appointment;
import com.clinic.appointment.domain.BaseEntity;
import com.clinic.appointment.domain.AppointmentHistory;
import com.clinic.appointment.domain.AppointmentStatus;
import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;
import com.clinic.appointment.domain.ScheduleSlot;
import com.clinic.appointment.domain.ScheduleSlotStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.persistence.EntityManager;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class AppointmentDataJpaTest {

    private static final LocalDate SLOT_DATE = LocalDate.of(2026, 1, 5);

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private DepartmentRepository departmentRepository;
    @Autowired
    private DoctorRepository doctorRepository;
    @Autowired
    private ScheduleSlotRepository scheduleSlotRepository;
    @Autowired
    private AppointmentRepository appointmentRepository;
    @Autowired
    private AppointmentHistoryRepository appointmentHistoryRepository;

    @Test
    void savesAndReadsBackWholeChainWithAssociationsAndAuditing() {
        Department department = departmentRepository.save(
                new Department("CARD", "Cardiology", "Heart clinic", true));
        Doctor doctor = doctorRepository.save(
                new Doctor(department, "Dr. Chen", "Chief Physician", true));
        ScheduleSlot slot = scheduleSlotRepository.save(newSlot(doctor, LocalTime.of(9, 0)));
        Appointment appointment = appointmentRepository.save(newAppointment(slot, 1001L));
        AppointmentHistory history = appointmentHistoryRepository.save(new AppointmentHistory(
                appointment, null, AppointmentStatus.BOOKED, "PATIENT:1001", null,
                LocalDateTime.of(2026, 1, 1, 10, 0)));

        entityManager.flush();
        entityManager.clear();

        Department foundDepartment = departmentRepository.findById(department.getId()).orElseThrow();
        Doctor foundDoctor = doctorRepository.findById(doctor.getId()).orElseThrow();
        ScheduleSlot foundSlot = scheduleSlotRepository.findById(slot.getId()).orElseThrow();
        Appointment foundAppointment = appointmentRepository.findById(appointment.getId()).orElseThrow();
        AppointmentHistory foundHistory = appointmentHistoryRepository.findById(history.getId()).orElseThrow();

        assertEquals("Cardiology", foundDoctor.getDepartment().getName());
        assertEquals("Dr. Chen", foundSlot.getDoctor().getName());
        assertEquals(slot.getId(), foundAppointment.getScheduleSlot().getId());
        assertEquals(appointment.getId(), foundHistory.getAppointment().getId());

        assertEquals(1001L, foundAppointment.getPatientId());
        assertEquals(AppointmentStatus.BOOKED, foundAppointment.getStatus());
        assertEquals(ScheduleSlotStatus.OPEN, foundAppointment.getScheduleSlot().getStatus());
        assertEquals("Cardiology", foundAppointment.getDepartmentNameSnapshot());
        assertEquals("Dr. Chen", foundAppointment.getDoctorNameSnapshot());
        assertEquals(SLOT_DATE, foundAppointment.getSlotDateSnapshot());
        assertEquals(LocalTime.of(9, 0), foundAppointment.getStartTimeSnapshot());
        assertNull(foundAppointment.getCancelledAt());
        assertNull(foundHistory.getFromStatus());
        assertEquals(AppointmentStatus.BOOKED, foundHistory.getToStatus());
        assertEquals("PATIENT:1001", foundHistory.getChangedBy());

        assertNotNull(foundSlot.getVersion());
        assertNotNull(foundAppointment.getVersion());
        for (BaseEntity entity : List.of(foundDepartment, foundDoctor, foundSlot, foundAppointment, foundHistory)) {
            assertNotNull(entity.getCreatedAt());
            assertNotNull(entity.getUpdatedAt());
        }
    }

    @Test
    void departmentCodeIsUnique() {
        departmentRepository.saveAndFlush(new Department("CARD", "Cardiology", null, true));

        assertThrows(DataIntegrityViolationException.class,
                () -> departmentRepository.saveAndFlush(new Department("CARD", "Duplicate", null, true)));
    }

    @Test
    void scheduleSlotDoctorDateStartIsUnique() {
        Doctor doctor = saveDoctor("CARD", "Dr. Chen", true);
        scheduleSlotRepository.saveAndFlush(newSlot(doctor, LocalTime.of(9, 0)));

        assertThrows(DataIntegrityViolationException.class,
                () -> scheduleSlotRepository.saveAndFlush(newSlot(doctor, LocalTime.of(9, 0))));
    }

    @Test
    void departmentAndDoctorQueriesFilterByCodeAndActive() {
        Department cardiology = departmentRepository.saveAndFlush(
                new Department("CARD", "Cardiology", null, true));
        departmentRepository.saveAndFlush(new Department("OLD", "Closed Dept", null, false));
        doctorRepository.saveAndFlush(new Doctor(cardiology, "Dr. Active", null, true));
        doctorRepository.saveAndFlush(new Doctor(cardiology, "Dr. Inactive", null, false));

        assertEquals("Cardiology", departmentRepository.findByCode("CARD").orElseThrow().getName());
        List<Department> activeDepartments = departmentRepository.findByActiveTrue();
        assertEquals(1, activeDepartments.size());
        assertEquals("CARD", activeDepartments.get(0).getCode());

        List<Doctor> activeDoctors = doctorRepository.findByDepartmentIdAndActiveTrue(cardiology.getId());
        assertEquals(1, activeDoctors.size());
        assertEquals("Dr. Active", activeDoctors.get(0).getName());
    }

    @Test
    void scheduleSlotQuerySupportsPaginationAndSorting() {
        Doctor doctor = saveDoctor("CARD", "Dr. Chen", true);
        scheduleSlotRepository.save(newSlot(doctor, LocalTime.of(9, 0)));
        scheduleSlotRepository.save(newSlot(doctor, LocalTime.of(10, 0)));
        scheduleSlotRepository.save(newSlot(doctor, LocalTime.of(11, 0)));
        entityManager.flush();
        entityManager.clear();

        Page<ScheduleSlot> page = scheduleSlotRepository
                .findByDoctor_Department_IdAndDoctor_IdAndSlotDate(
                        doctor.getDepartment().getId(), doctor.getId(), SLOT_DATE,
                        PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "startTime")));

        assertEquals(3, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        assertEquals(List.of(LocalTime.of(11, 0), LocalTime.of(10, 0)),
                page.getContent().stream().map(ScheduleSlot::getStartTime).toList());
        assertEquals("Dr. Chen", page.getContent().get(0).getDoctor().getName());
        assertEquals("Cardiology", page.getContent().get(0).getDoctor().getDepartment().getName());
    }

    @Test
    void appointmentsByPatientIdAreCorrectAndPaged() {
        Doctor doctor = saveDoctor("CARD", "Dr. Chen", true);
        ScheduleSlot firstSlot = scheduleSlotRepository.save(newSlot(doctor, LocalTime.of(9, 0)));
        ScheduleSlot secondSlot = scheduleSlotRepository.save(newSlot(doctor, LocalTime.of(10, 0)));
        appointmentRepository.save(newAppointment(firstSlot, 1001L));
        Appointment second = appointmentRepository.save(newAppointment(secondSlot, 1001L));
        appointmentRepository.save(newAppointment(firstSlot, 2002L));

        Page<Appointment> page = appointmentRepository.findByPatientId(
                1001L, PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id")));

        assertEquals(2, page.getTotalElements());
        assertEquals(1, page.getContent().size());
        assertEquals(second.getId(), page.getContent().get(0).getId());
        assertTrue(page.getContent().stream().allMatch(a -> a.getPatientId() == 1001L));
    }

    @Test
    void appointmentHistoryIsOrderedByChangedAt() {
        Doctor doctor = saveDoctor("CARD", "Dr. Chen", true);
        ScheduleSlot slot = scheduleSlotRepository.save(newSlot(doctor, LocalTime.of(9, 0)));
        Appointment appointment = appointmentRepository.save(newAppointment(slot, 1001L));
        appointmentHistoryRepository.save(new AppointmentHistory(
                appointment, AppointmentStatus.BOOKED, AppointmentStatus.CHECKED_IN, "RECEPTIONIST", null,
                LocalDateTime.of(2026, 1, 5, 9, 5)));
        appointmentHistoryRepository.save(new AppointmentHistory(
                appointment, null, AppointmentStatus.BOOKED, "PATIENT:1001", null,
                LocalDateTime.of(2026, 1, 1, 10, 0)));

        List<AppointmentHistory> histories =
                appointmentHistoryRepository.findByAppointmentIdOrderByChangedAtAsc(appointment.getId());

        assertEquals(2, histories.size());
        assertEquals(AppointmentStatus.BOOKED, histories.get(0).getToStatus());
        assertNull(histories.get(0).getFromStatus());
        assertEquals(AppointmentStatus.CHECKED_IN, histories.get(1).getToStatus());
    }

    private Doctor saveDoctor(String code, String doctorName, boolean active) {
        Department department = departmentRepository.saveAndFlush(
                new Department(code, "Cardiology", null, true));
        return doctorRepository.saveAndFlush(new Doctor(department, doctorName, null, active));
    }

    private ScheduleSlot newSlot(Doctor doctor, LocalTime startTime) {
        return new ScheduleSlot(doctor, SLOT_DATE, startTime, startTime.plusMinutes(30),
                10, 0, ScheduleSlotStatus.OPEN);
    }

    private Appointment newAppointment(ScheduleSlot slot, Long patientId) {
        return new Appointment(slot, patientId, AppointmentStatus.BOOKED,
                "Cardiology", "Dr. Chen", slot.getSlotDate(), slot.getStartTime(), slot.getEndTime(),
                LocalDateTime.of(2026, 1, 1, 10, 0), null);
    }
}
