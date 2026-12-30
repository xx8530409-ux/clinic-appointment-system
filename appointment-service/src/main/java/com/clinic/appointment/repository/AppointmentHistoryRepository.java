package com.clinic.appointment.repository;

import com.clinic.appointment.domain.AppointmentHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppointmentHistoryRepository extends JpaRepository<AppointmentHistory, Long> {

    List<AppointmentHistory> findByAppointmentIdOrderByChangedAtAsc(Long appointmentId);

    /** History for one appointment, oldest first: changedAt ascending, id ascending as the stable tiebreaker. */
    List<AppointmentHistory> findByAppointmentIdOrderByChangedAtAscIdAsc(Long appointmentId);
}
