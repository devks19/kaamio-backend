package com.employee.main.features.organization.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "UpdateDesignationRequest", description = "Job designation update payload")
public record UpdateDesignationRequest(
        @Schema(description = "Designation code", example = "TECH_SENIOR", minLength = 2, maxLength = 32, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Designation code is required")
        @Size(min = 2, max = 32, message = "Designation code must be between 2 and 32 characters")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Designation code must contain only letters, digits, underscores, or hyphens")
        String code,

        @Schema(description = "Designation title", example = "Senior Field Technician", minLength = 2, maxLength = 120, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Designation title is required")
        @Size(min = 2, max = 120, message = "Designation title must be between 2 and 120 characters")
        String title,

        @Schema(description = "Grade level (1-100)", example = "6", minimum = "1", maximum = "100", nullable = true)
        @Min(value = 1, message = "Grade level must be at least 1")
        @Max(value = 100, message = "Grade level must not exceed 100")
        Integer gradeLevel,

        @Schema(description = "Description", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Designation description must not exceed 255 characters")
        String description,

        @Schema(description = "Active flag", example = "true", nullable = true)
        Boolean active,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
