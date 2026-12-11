package com.employee.main.features.employee.infrastructure.persistence.adapter;

import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import com.employee.main.features.organization.application.port.out.OrganizationReferencePort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OrganizationReferenceAdapter implements OrganizationReferencePort {

    private final JpaEmployeeRepository employeeRepository;

    @Override
    public boolean isDepartmentAssigned(UUID departmentId) {
        return employeeRepository.existsByDepartmentId(departmentId);
    }

    @Override
    public boolean isDesignationAssigned(UUID designationId) {
        return employeeRepository.existsByDesignationId(designationId);
    }
}
