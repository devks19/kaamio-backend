package com.auth.main.features.rbac.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.Set;
import java.util.UUID;

@Schema(name = "EvaluatePermissionsRequest", description = "Authorization policy check request for a user")
public record EvaluatePermissionsRequest(
        @Schema(description = "Target user UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "User ID is required")
        UUID userId,

        @Schema(description = "Permission codes to verify", example = "[\"core:booking:create\"]", nullable = true)
        Set<String> requiredPermissions,

        @Schema(description = "Role names to verify", example = "[\"CUSTOMER\"]", nullable = true)
        Set<String> requiredRoles,

        @Schema(description = "If true, all listed permissions/roles must match; otherwise any match suffices", example = "true")
        boolean requireAll
) {
}
