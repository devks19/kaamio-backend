package com.employee.main.features.employee.api.dto.request;

import com.employee.main.features.employee.domain.enums.EmploymentStatus;
import com.employee.main.features.employee.domain.enums.EmploymentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

@Schema(name = "CreateEmployeeRequest", description = "Employee onboarding creation payload")
public record CreateEmployeeRequest(
        @Schema(description = "Linked Auth Service user UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "authUserId is required")
        UUID authUserId,

        @Schema(description = "Optional User Service profile UUID", format = "uuid", nullable = true)
        UUID userProfileId,

        @Schema(description = "Unique corporate work email", example = "priya.nair@kaamio.com", format = "email", maxLength = 255, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Work email is required")
        @Email(message = "Work email must be valid")
        @Size(max = 255, message = "Work email must not exceed 255 characters")
        String workEmail,

        @Schema(description = "Full legal name of the employee", example = "Priya Nair", minLength = 2, maxLength = 160, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 160, message = "Full name must be between 2 and 160 characters")
        String fullName,

        @Schema(description = "Display job title", example = "Field Operations Lead", maxLength = 120, nullable = true)
        @Size(max = 120, message = "Job title must not exceed 120 characters")
        String jobTitle,

        @Schema(description = "Department UUID", format = "uuid", nullable = true)
        UUID departmentId,

        @Schema(description = "Designation UUID", format = "uuid", nullable = true)
        UUID designationId,

        @Schema(description = "Reporting manager employee UUID", format = "uuid", nullable = true)
        UUID managerId,

        @Schema(description = "Employment engagement category", example = "FULL_TIME", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Employment type is required")
        EmploymentType employmentType,

        @Schema(description = "Optional initial employment status (defaults according to domain rule)", example = "ACTIVE", nullable = true)
        EmploymentStatus employmentStatus,

        @Schema(description = "Employee start/joining date", example = "2026-12-01", format = "date", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Joining date is required")
        LocalDate joiningDate,

        @Schema(description = "Primary office or field base location", example = "Bengaluru Hub", maxLength = 120, nullable = true)
        @Size(max = 120, message = "Work location must not exceed 120 characters")
        String workLocation
) {
}
