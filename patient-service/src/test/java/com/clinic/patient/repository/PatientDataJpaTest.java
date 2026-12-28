package com.clinic.patient.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.clinic.patient.domain.BaseEntity;
import com.clinic.patient.domain.Gender;
import com.clinic.patient.domain.Patient;
import com.clinic.patient.domain.ReminderLog;
import com.clinic.patient.domain.ReminderStatus;
import com.clinic.patient.domain.ReminderType;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class PatientDataJpaTest {

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PatientRepository patientRepository;
    @Autowired
    private ReminderLogRepository reminderLogRepository;

    @Test
    void savesAndReadsBackPatientAndReminderLogWithAssociationAndAuditing() {
        Patient patient = patientRepository.save(newPatient("kc-sub-1", "Demo One", "demo1@example.com", true));
        ReminderLog reminder = reminderLogRepository.save(newReminder(patient, 501L, "evt-1",
                LocalDateTime.of(2026, 1, 4, 9, 0)));

        entityManager.flush();
        entityManager.clear();

        Patient foundPatient = patientRepository.findById(patient.getId()).orElseThrow();
        ReminderLog foundReminder = reminderLogRepository.findById(reminder.getId()).orElseThrow();

        assertEquals("Demo One", foundReminder.getPatient().getName());
        assertEquals(patient.getId(), foundReminder.getPatient().getId());
        assertEquals(501L, foundReminder.getAppointmentId());
        assertEquals(ReminderType.APPOINTMENT_BOOKED, foundReminder.getReminderType());
        assertEquals(ReminderStatus.PENDING, foundReminder.getStatus());
        assertNull(foundReminder.getSentAt());
        assertEquals(0, foundReminder.getRetryCount());
        assertNotNull(foundPatient.getVersion());

        assertEquals(patient.getId(),
                patientRepository.findByKeycloakSubject("kc-sub-1").orElseThrow().getId());
        assertEquals(reminder.getId(),
                reminderLogRepository.findByEventId("evt-1").orElseThrow().getId());

        for (BaseEntity entity : List.of(foundPatient, foundReminder)) {
            assertNotNull(entity.getCreatedAt());
            assertNotNull(entity.getUpdatedAt());
        }
    }

    @Test
    void keycloakSubjectIsUniqueWhenPresentButNullSubjectsMayCoexist() {
        // Null subjects (unlinked patients, e.g. demo seed) do not collide.
        patientRepository.saveAndFlush(newPatient(null, "Demo Three", "demo3@example.com", true));
        patientRepository.saveAndFlush(newPatient(null, "Demo Four", "demo4@example.com", true));
        patientRepository.saveAndFlush(newPatient("kc-sub-1", "Demo One", "demo1@example.com", true));
        assertEquals(3, patientRepository.count());

        assertThrows(DataIntegrityViolationException.class,
                () -> patientRepository.saveAndFlush(newPatient("kc-sub-1", "Demo Two", "demo2@example.com", true)));
    }

    @Test
    void eventIdIsUnique() {
        Patient patient = patientRepository.save(newPatient("kc-sub-1", "Demo One", "demo1@example.com", true));
        reminderLogRepository.saveAndFlush(newReminder(patient, 501L, "evt-1",
                LocalDateTime.of(2026, 1, 4, 9, 0)));

        assertThrows(DataIntegrityViolationException.class,
                () -> reminderLogRepository.saveAndFlush(newReminder(patient, 502L, "evt-1",
                        LocalDateTime.of(2026, 1, 5, 9, 0))));
    }

    @Test
    void blankPhoneCannotBeSaved() {
        Patient patient = new Patient("kc-sub-1", "Demo One", "   ", "demo1@example.com",
                LocalDate.of(1990, 1, 1), Gender.FEMALE, true);

        assertThrows(ConstraintViolationException.class, () -> patientRepository.saveAndFlush(patient));
    }

    @Test
    void nullBirthDateCannotBeSaved() {
        Patient patient = new Patient("kc-sub-1", "Demo One", "0900-000-001", "demo1@example.com",
                null, Gender.FEMALE, true);

        assertThrows(ConstraintViolationException.class, () -> patientRepository.saveAndFlush(patient));
    }

    @Test
    void genderHasOnlyFemaleMaleNeutral() {
        assertEquals(List.of(Gender.FEMALE, Gender.MALE, Gender.NEUTRAL), List.of(Gender.values()));
    }

    @Test
    void patientQueriesByEmailListAndActivePage() {
        patientRepository.save(newPatient("kc-sub-1", "Amy Demo", "shared@example.com", true));
        patientRepository.save(newPatient(null, "Ben Demo", "shared@example.com", true));
        patientRepository.save(newPatient(null, "Cid Demo", "other@example.com", false));

        // Email is deliberately not unique, so the query returns a list.
        assertEquals(2, patientRepository.findByEmail("shared@example.com").size());

        Page<Patient> active = patientRepository.findByActiveTrue(
                PageRequest.of(0, 10, Sort.by(Sort.Direction.ASC, "name")));
        assertEquals(2, active.getTotalElements());
        assertTrue(active.getContent().stream().allMatch(Patient::isActive));
    }

    @Test
    void remindersByPatientSupportPaginationAndSorting() {
        Patient patient = patientRepository.save(newPatient("kc-sub-1", "Demo One", "demo1@example.com", true));
        Patient other = patientRepository.save(newPatient("kc-sub-2", "Demo Two", "demo2@example.com", true));
        reminderLogRepository.save(newReminder(patient, 501L, "evt-1", LocalDateTime.of(2026, 1, 4, 9, 0)));
        reminderLogRepository.save(newReminder(patient, 502L, "evt-2", LocalDateTime.of(2026, 1, 5, 9, 0)));
        reminderLogRepository.save(newReminder(patient, 503L, "evt-3", LocalDateTime.of(2026, 1, 6, 9, 0)));
        reminderLogRepository.save(newReminder(other, 504L, "evt-4", LocalDateTime.of(2026, 1, 7, 9, 0)));

        Page<ReminderLog> page = reminderLogRepository.findByPatient_Id(patient.getId(),
                PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "scheduledAt")));

        assertEquals(3, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        assertEquals(List.of("evt-3", "evt-2"),
                page.getContent().stream().map(ReminderLog::getEventId).toList());
    }

    @Test
    void remindersByAppointmentAreOrderedByScheduledAt() {
        Patient patient = patientRepository.save(newPatient("kc-sub-1", "Demo One", "demo1@example.com", true));
        reminderLogRepository.save(newReminder(patient, 777L, "evt-late", LocalDateTime.of(2026, 1, 6, 9, 0)));
        reminderLogRepository.save(newReminder(patient, 777L, "evt-early", LocalDateTime.of(2026, 1, 4, 9, 0)));
        reminderLogRepository.save(newReminder(patient, 888L, "evt-other", LocalDateTime.of(2026, 1, 3, 9, 0)));

        List<ReminderLog> reminders = reminderLogRepository.findByAppointmentIdOrderByScheduledAtAsc(777L);

        assertEquals(List.of("evt-early", "evt-late"),
                reminders.stream().map(ReminderLog::getEventId).toList());
    }

    private Patient newPatient(String keycloakSubject, String name, String email, boolean active) {
        return new Patient(keycloakSubject, name, "0900-000-000", email,
                LocalDate.of(1990, 1, 1), Gender.FEMALE, active);
    }

    private ReminderLog newReminder(Patient patient, Long appointmentId, String eventId, LocalDateTime scheduledAt) {
        return new ReminderLog(patient, appointmentId, eventId, ReminderType.APPOINTMENT_BOOKED,
                ReminderStatus.PENDING, scheduledAt, null, "Demo reminder", 0, null);
    }
}
