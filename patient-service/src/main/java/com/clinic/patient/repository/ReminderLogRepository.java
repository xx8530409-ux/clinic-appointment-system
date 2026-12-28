package com.clinic.patient.repository;

import com.clinic.patient.domain.ReminderLog;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReminderLogRepository extends JpaRepository<ReminderLog, Long> {

    /** Idempotency check for the stage-5 RabbitMQ consumer. */
    Optional<ReminderLog> findByEventId(String eventId);

    Page<ReminderLog> findByPatient_Id(Long patientId, Pageable pageable);

    List<ReminderLog> findByAppointmentIdOrderByScheduledAtAsc(Long appointmentId);
}
