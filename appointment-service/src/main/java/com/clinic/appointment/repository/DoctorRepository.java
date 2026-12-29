package com.clinic.appointment.repository;

import com.clinic.appointment.domain.Doctor;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DoctorRepository extends JpaRepository<Doctor, Long> {

    List<Doctor> findByDepartmentIdAndActiveTrue(Long departmentId);

    /** All active doctors with department fetched in the same query (avoids N+1), id ascending. */
    @EntityGraph(attributePaths = "department")
    List<Doctor> findByActiveTrueOrderByIdAsc();

    /** Active doctors of active departments only, department fetched together (avoids N+1), id ascending. */
    @EntityGraph(attributePaths = "department")
    List<Doctor> findByActiveTrueAndDepartmentActiveTrueOrderByIdAsc();

    /** Active doctors of one department with department fetched in the same query (avoids N+1), id ascending. */
    @EntityGraph(attributePaths = "department")
    List<Doctor> findByDepartmentIdAndActiveTrueOrderByIdAsc(Long departmentId);

    /** Active doctors (active department enforced too) of one department, department fetched together, id ascending. */
    @EntityGraph(attributePaths = "department")
    List<Doctor> findByDepartmentIdAndDepartmentActiveTrueAndActiveTrueOrderByIdAsc(Long departmentId);
}
