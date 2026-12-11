package com.employee.main.features.employee.api.dto.response;

import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Schema(name = "EmployeeResponse", description = "Full employee record with organizational bindings and lifecycle status")
public record EmployeeResponse(
        @Schema(description = "Employee UUID", format = "uuid")
        UUID employeeId,
        @Schema(description = "Linked Auth Service user UUID", format = "uuid")
        UUID authUserId,
        @Schema(description = "Linked User Service profile UUID", format = "uuid", nullable = true)
        UUID userProfileId,
        @Schema(description = "Concurrency-safe database-generated employee code", example = "EMP-2026-0001")
        String employeeCode,
        @Schema(description = "Work email", example = "priya.nair@kaamio.com", format = "email")
        String workEmail,
        @Schema(description = "Full name", example = "Priya Nair")
        String fullName,
        @Schema(description = "Job title", example = "Field Operations Lead", nullable = true)
        String jobTitle,
        @Schema(description = "Assigned department UUID", format = "uuid", nullable = true)
        UUID departmentId,
        @Schema(description = "Assigned department code", example = "OPS", nullable = true)
        String departmentCode,
        @Schema(description = "Assigned department name", example = "Operations", nullable = true)
        String departmentName,
        @Schema(description = "Assigned designation UUID", format = "uuid", nullable = true)
        UUID designationId,
        @Schema(description = "Assigned designation code", example = "OPS_LEAD", nullable = true)
        String designationCode,
        @Schema(description = "Assigned designation title", example = "Operations Lead", nullable = true)
        String designationTitle,
        @Schema(description = "Reporting manager employee UUID", format = "uuid", nullable = true)
        UUID managerId,
        @Schema(description = "Employment engagement type", example = "FULL_TIME")
        EmploymentType employmentType,
        @Schema(description = "Employee business status", example = "ACTIVE")
        EmploymentStatus employmentStatus,
        @Schema(description = "Synchronized Auth account state", example = "ACTIVE")
        AccountLifecycleState accountStatus,
        @Schema(description = "Joining date", example = "2026-12-01", format = "date")
        LocalDate joiningDate,
        @Schema(description = "Termination date when separated", format = "date", nullable = true)
        LocalDate terminationDate,
        @Schema(description = "Work location", example = "Bengaluru Hub", nullable = true)
        String workLocation,
        @Schema(description = "Optimistic locking version", example = "1")
        long version,
        @Schema(description = "UTC creation timestamp")
        Instant createdAt,
        @Schema(description = "UTC last update timestamp")
        Instant updatedAt
) {
    public static EmployeeResponse from(EmployeeEntity entity) {
        return new EmployeeResponse(
                entity.getId(),
                entity.getAuthUserId(),
                entity.getUserProfileId(),
                entity.getEmployeeCode(),
                entity.getWorkEmail(),
                entity.getFullName(),
                entity.getJobTitle(),
                entity.getDepartment() != null ? entity.getDepartment().getId() : null,
                entity.getDepartment() != null ? entity.getDepartment().getCode() : null,
                entity.getDepartment() != null ? entity.getDepartment().getName() : null,
                entity.getDesignation() != null ? entity.getDesignation().getId() : null,
                entity.getDesignation() != null ? entity.getDesignation().getCode() : null,
                entity.getDesignation() != null ? entity.getDesignation().getTitle() : null,
                entity.getManagerId(),
                entity.getEmploymentType(),
                entity.getEmploymentStatus(),
                entity.getAccountStatus(),
                entity.getJoiningDate(),
                entity.getTerminationDate(),
                entity.getWorkLocation(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
