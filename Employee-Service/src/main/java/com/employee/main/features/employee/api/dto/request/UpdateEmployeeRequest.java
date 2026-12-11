package com.employee.main.features.employee.api.dto.request;

import com.employee.main.features.employee.domain.enums.EmploymentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

@Schema(name = "UpdateEmployeeRequest", description = "Full replacement payload for core employee fields")
public record UpdateEmployeeRequest(
        @Schema(description = "Corporate work email", example = "priya.nair@kaamio.com", format = "email", maxLength = 255, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Work email is required")
        @Email(message = "Work email must be valid")
        @Size(max = 255, message = "Work email must not exceed 255 characters")
        String workEmail,

        @Schema(description = "Full name", example = "Priya Nair", minLength = 2, maxLength = 160, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 160, message = "Full name must be between 2 and 160 characters")
        String fullName,

        @Schema(description = "Job title", maxLength = 120, nullable = true)
        @Size(max = 120, message = "Job title must not exceed 120 characters")
        String jobTitle,

        @Schema(description = "Employment engagement category", example = "FULL_TIME", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Employment type is required")
        EmploymentType employmentType,

        @Schema(description = "Joining date", example = "2026-12-01", format = "date", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Joining date is required")
        LocalDate joiningDate,

        @Schema(description = "Work location", maxLength = 120, nullable = true)
        @Size(max = 120, message = "Work location must not exceed 120 characters")
        String workLocation,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
