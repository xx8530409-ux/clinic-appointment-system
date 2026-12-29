package com.clinic.appointment.repository;

import com.clinic.appointment.domain.Department;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DepartmentRepository extends JpaRepository<Department, Long> {

    Optional<Department> findByCode(String code);

    List<Department> findByActiveTrue();

    /** Active departments in stable id-ascending order (query API contract). */
    List<Department> findByActiveTrueOrderByIdAsc();
}
