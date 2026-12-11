package com.employee.main.features.employee.api.dto.request;

import com.employee.main.features.employee.domain.enums.EmploymentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

@Schema(name = "PatchEmployeeRequest", description = "Partial update payload for employee details")
public record PatchEmployeeRequest(
        @Schema(description = "Updated corporate email", example = "priya.nair@kaamio.com", format = "email", nullable = true)
        @Email(message = "Work email must be valid")
        @Size(max = 255, message = "Work email must not exceed 255 characters")
        String workEmail,

        @Schema(description = "Updated full name", minLength = 2, maxLength = 160, nullable = true)
        @Size(min = 2, max = 160, message = "Full name must be between 2 and 160 characters")
        String fullName,

        @Schema(description = "Updated job title", maxLength = 120, nullable = true)
        @Size(max = 120, message = "Job title must not exceed 120 characters")
        String jobTitle,

        @Schema(description = "Updated employment type", example = "FULL_TIME", nullable = true)
        EmploymentType employmentType,

        @Schema(description = "Updated joining date", format = "date", nullable = true)
        LocalDate joiningDate,

        @Schema(description = "Updated work location", maxLength = 120, nullable = true)
        @Size(max = 120, message = "Work location must not exceed 120 characters")
        String workLocation,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
