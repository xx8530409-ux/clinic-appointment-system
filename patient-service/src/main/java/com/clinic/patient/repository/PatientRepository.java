package com.clinic.patient.repository;

import com.clinic.patient.domain.Patient;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatientRepository extends JpaRepository<Patient, Long> {

    Optional<Patient> findByKeycloakSubject(String keycloakSubject);

    /** Email is intentionally not unique (see Patient), so this returns a list. */
    List<Patient> findByEmail(String email);

    Page<Patient> findByActiveTrue(Pageable pageable);
}
