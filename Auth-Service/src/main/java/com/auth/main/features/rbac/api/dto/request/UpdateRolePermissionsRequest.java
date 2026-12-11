package com.auth.main.features.rbac.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

@Schema(name = "UpdateRolePermissionsRequest", description = "Replacement permission code set for a role")
public record UpdateRolePermissionsRequest(
        @Schema(description = "Set of permission codes to assign to the role", example = "[\"auth:account:read\", \"auth:role:read\"]", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Permission codes set is required")
        Set<String> permissionCodes
) {
}
