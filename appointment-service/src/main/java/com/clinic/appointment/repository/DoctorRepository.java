package com.clinic.appointment.repository;

import com.clinic.appointment.domain.Doctor;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DoctorRepository extends JpaRepository<Doctor, Long> {

    List<Doctor> findByDepartmentIdAndActiveTrue(Long departmentId);
}
