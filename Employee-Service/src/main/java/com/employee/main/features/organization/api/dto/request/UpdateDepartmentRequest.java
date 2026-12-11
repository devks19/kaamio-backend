package com.employee.main.features.organization.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "UpdateDepartmentRequest", description = "Department update payload")
public record UpdateDepartmentRequest(
        @Schema(description = "Department code", example = "FIELD_OPS", minLength = 2, maxLength = 32, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Department code is required")
        @Size(min = 2, max = 32, message = "Department code must be between 2 and 32 characters")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Department code must contain only letters, digits, underscores, or hyphens")
        String code,

        @Schema(description = "Department name", example = "Field Operations", minLength = 2, maxLength = 120, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Department name is required")
        @Size(min = 2, max = 120, message = "Department name must be between 2 and 120 characters")
        String name,

        @Schema(description = "Description", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Department description must not exceed 255 characters")
        String description,

        @Schema(description = "Active flag", example = "true", nullable = true)
        Boolean active,

        @Schema(description = "Expected optimistic locking version", nullable = true)
        Long version
) {
}
