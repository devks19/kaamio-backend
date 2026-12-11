package com.auth.main.features.rbac.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

@Schema(name = "UpdateRoleRequest", description = "Partial or full update payload for role metadata")
public record UpdateRoleRequest(
        @Schema(description = "Updated unique role name", example = "SENIOR_OPERATIONS_ANALYST", minLength = 3, maxLength = 64, nullable = true)
        @Size(min = 3, max = 64, message = "Role name must be between 3 and 64 characters")
        String name,

        @Schema(description = "Updated role description", example = "Senior operations read-only role", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Description must not exceed 255 characters")
        String description,

        @Schema(description = "Updated hierarchy level (1-999)", example = "60", minimum = "1", maximum = "999", nullable = true)
        @Min(value = 1, message = "Hierarchy level must be at least 1")
        @Max(value = 999, message = "Hierarchy level must not exceed 999")
        Integer hierarchyLevel
) {
}
