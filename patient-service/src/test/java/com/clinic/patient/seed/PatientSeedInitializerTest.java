package com.clinic.patient.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.clinic.patient.domain.Gender;
import com.clinic.patient.repository.PatientRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class PatientSeedInitializerTest {

    @Autowired
    private PatientRepository patientRepository;

    @Test
    void seedingTwiceDoesNotDuplicateDemoPatients() {
        PatientSeedInitializer initializer = new PatientSeedInitializer(patientRepository);

        initializer.seed();
        long countAfterFirstRun = patientRepository.count();
        initializer.seed();

        assertEquals(2, countAfterFirstRun);
        assertEquals(2, patientRepository.count());
        assertEquals(1, patientRepository.findByEmail("demo-patient-1@example.com").size());
        assertEquals(1, patientRepository.findByEmail("demo-patient-2@example.com").size());
        assertTrue(patientRepository.findAll().stream().allMatch(p -> p.getKeycloakSubject() == null));
        assertTrue(patientRepository.findAll().stream().allMatch(p -> p.isActive()));
        assertTrue(patientRepository.findAll().stream().allMatch(p ->
                p.getPhone() != null && !p.getPhone().isBlank()
                        && p.getBirthDate() != null
                        && List.of(Gender.values()).contains(p.getGender())));
    }
}
