package com.clinic.appointment.repository;

import com.clinic.appointment.domain.Appointment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    @EntityGraph(attributePaths = "scheduleSlot")  // 避免N+1
    Page<Appointment> findByPatientId(Long patientId, Pageable pageable);
}
