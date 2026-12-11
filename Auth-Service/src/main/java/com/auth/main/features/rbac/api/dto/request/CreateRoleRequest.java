package com.auth.main.features.rbac.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Set;

@Schema(name = "CreateRoleRequest", description = "Request payload to create a new RBAC role")
public record CreateRoleRequest(
        @Schema(description = "Unique uppercase role name", example = "OPERATIONS_ANALYST", minLength = 3, maxLength = 64, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Role name is required")
        @Size(min = 3, max = 64, message = "Role name must be between 3 and 64 characters")
        String name,

        @Schema(description = "Role summary description", example = "Read-only operations audit role", maxLength = 255, nullable = true)
        @Size(max = 255, message = "Description must not exceed 255 characters")
        String description,

        @Schema(description = "Priority level used to guard against privilege escalation (1-999)", example = "50", minimum = "1", maximum = "999", requiredMode = Schema.RequiredMode.REQUIRED)
        @Min(value = 1, message = "Hierarchy level must be at least 1")
        @Max(value = 999, message = "Hierarchy level must not exceed 999")
        int hierarchyLevel,

        @Schema(description = "Optional set of permission codes initially granted to this role", example = "[\"auth:account:read\"]", nullable = true)
        Set<String> permissionCodes
) {
}
