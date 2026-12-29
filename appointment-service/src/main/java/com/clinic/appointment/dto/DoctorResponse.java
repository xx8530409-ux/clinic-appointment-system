package com.clinic.appointment.dto;

import com.clinic.appointment.domain.Department;
import com.clinic.appointment.domain.Doctor;

/** Doctor API view, including its department (fetched together, no per-row query). */
public record DoctorResponse(Long id, String name, Long departmentId, String departmentCode, String departmentName) {

    public static DoctorResponse from(Doctor doctor) {
        Department department = doctor.getDepartment();
        return new DoctorResponse(
                doctor.getId(),
                doctor.getName(),
                department.getId(),
                department.getCode(),
                department.getName());
    }
}
