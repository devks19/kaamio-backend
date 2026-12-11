package com.employee.main.features.organization.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "CreateDepartmentRequest", description = "Request payload to create a new organizational department")
public record CreateDepartmentRequest(
        @Schema(description = "Unique department code", example = "FIELD_OPS", minLength = 2, maxLength = 32, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Department code is required")
        @Size(min = 2, max = 32, message = "Department code must be between 2 and 32 characters")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Department code must contain only letters, digits, underscores, or hyphens")
        String code,

        @Schema(description = "Department display name", example = "Field Operations", minLength = 2, maxLength = 120, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Department name is required")
        @Size(min = 2, max = 120, message = "Department name must be between 2 and 120 characters")
        String name,

        @Schema(description = "Department summary description", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Department description must not exceed 255 characters")
        String description
) {
}
