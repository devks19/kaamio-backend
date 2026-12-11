package com.employee.main.features.organization.application.port.out;

import java.util.UUID;

public interface OrganizationReferencePort {

    boolean isDepartmentAssigned(UUID departmentId);

    boolean isDesignationAssigned(UUID designationId);
}
