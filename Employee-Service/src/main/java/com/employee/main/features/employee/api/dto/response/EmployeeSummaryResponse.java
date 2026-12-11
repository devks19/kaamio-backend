package com.employee.main.features.employee.api.dto.response;

import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.UUID;

@Schema(name = "EmployeeSummaryResponse", description = "Compact employee projection returned in paginated listings")
public record EmployeeSummaryResponse(
        @Schema(description = "Employee UUID", format = "uuid")
        UUID employeeId,
        @Schema(description = "Auth user UUID", format = "uuid")
        UUID authUserId,
        @Schema(description = "Unique employee code", example = "EMP-2026-0001")
        String employeeCode,
        @Schema(description = "Work email", example = "priya.nair@kaamio.com", format = "email")
        String workEmail,
        @Schema(description = "Full name", example = "Priya Nair")
        String fullName,
        @Schema(description = "Job title", nullable = true)
        String jobTitle,
        @Schema(description = "Department UUID", format = "uuid", nullable = true)
        UUID departmentId,
        @Schema(description = "Department name", nullable = true)
        String departmentName,
        @Schema(description = "Designation UUID", format = "uuid", nullable = true)
        UUID designationId,
        @Schema(description = "Designation title", nullable = true)
        String designationTitle,
        @Schema(description = "Manager employee UUID", format = "uuid", nullable = true)
        UUID managerId,
        @Schema(description = "Employment engagement type", example = "FULL_TIME")
        EmploymentType employmentType,
        @Schema(description = "Employment business status", example = "ACTIVE")
        EmploymentStatus employmentStatus,
        @Schema(description = "Synchronized Auth account state", example = "ACTIVE")
        AccountLifecycleState accountStatus,
        @Schema(description = "Joining date", format = "date")
        LocalDate joiningDate
) {
    public static EmployeeSummaryResponse from(EmployeeEntity entity) {
        return new EmployeeSummaryResponse(
                entity.getId(),
                entity.getAuthUserId(),
                entity.getEmployeeCode(),
                entity.getWorkEmail(),
                entity.getFullName(),
                entity.getJobTitle(),
                entity.getDepartment() != null ? entity.getDepartment().getId() : null,
                entity.getDepartment() != null ? entity.getDepartment().getName() : null,
                entity.getDesignation() != null ? entity.getDesignation().getId() : null,
                entity.getDesignation() != null ? entity.getDesignation().getTitle() : null,
                entity.getManagerId(),
                entity.getEmploymentType(),
                entity.getEmploymentStatus(),
                entity.getAccountStatus(),
                entity.getJoiningDate()
        );
    }
}
