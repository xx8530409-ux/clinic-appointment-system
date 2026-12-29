package com.clinic.appointment.dto;

import com.clinic.appointment.domain.Department;

/** Department API view. Field names follow the {@link Department} entity. */
public record DepartmentResponse(Long id, String code, String name) {

    public static DepartmentResponse from(Department department) {
        return new DepartmentResponse(department.getId(), department.getCode(), department.getName());
    }
}
