package com.auth.main.features.rbac.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Set;
import java.util.UUID;

@Schema(name = "PermissionEvaluationResponse", description = "Authorization policy evaluation outcome for a user")
public record PermissionEvaluationResponse(
        @Schema(description = "Evaluated user UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,

        @Schema(description = "Whether the evaluated account is currently active", example = "true")
        boolean active,

        @Schema(description = "Whether the user satisfies the requested permission/role criteria", example = "true")
        boolean allowed,

        @Schema(description = "Assigned role names", example = "[\"CUSTOMER\"]")
        Set<String> roles,

        @Schema(description = "Effective permission codes granted to the user", example = "[\"core:booking:create\"]")
        Set<String> effectivePermissions
) {
}
