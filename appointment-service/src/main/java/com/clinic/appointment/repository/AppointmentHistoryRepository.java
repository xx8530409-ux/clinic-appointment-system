package com.clinic.appointment.repository;

import com.clinic.appointment.domain.AppointmentHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppointmentHistoryRepository extends JpaRepository<AppointmentHistory, Long> {

    List<AppointmentHistory> findByAppointmentIdOrderByChangedAtAsc(Long appointmentId);
}
