package com.clinic.patient.seed;

import com.clinic.patient.domain.Gender;
import com.clinic.patient.domain.Patient;
import com.clinic.patient.repository.PatientRepository;
import java.time.LocalDate;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Idempotent demo seed: demo patients are keyed by their example.com email.
 * keycloakSubject stays null (unlinked); no ReminderLog rows are seeded, so no
 * fake RabbitMQ event is implied. Disabled in the test profile and when
 * app.seed.enabled=false (SEED_ENABLED).
 */
@Component
@Profile("!test")
@ConditionalOnProperty(prefix = "app.seed", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PatientSeedInitializer implements ApplicationRunner {

    private final PatientRepository patientRepository;

    public PatientSeedInitializer(PatientRepository patientRepository) {
        this.patientRepository = patientRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    public void seed() { // 系統第一次啟動時，自動放進資料庫的初始示範資料，這些不是真實病人資料，只是讓測試和Demo 時一啟動就有資料可以用

        findOrCreateDemoPatient("示範病人甲", "0900-000-001", "demo-patient-1@example.com",
                LocalDate.of(1990, 1, 1), Gender.FEMALE);
        findOrCreateDemoPatient("示範病人乙", "0900-000-002", "demo-patient-2@example.com",
                LocalDate.of(1985, 6, 15), Gender.MALE);
    }

    private void findOrCreateDemoPatient(String name, String phone, String email,
                                         LocalDate birthDate, Gender gender) {
        if (patientRepository.findByEmail(email).isEmpty()) {
            patientRepository.save(new Patient(null, name, phone, email, birthDate, gender, true));
        }
    }
}
