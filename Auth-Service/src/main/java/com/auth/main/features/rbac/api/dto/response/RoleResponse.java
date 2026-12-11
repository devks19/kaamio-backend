package com.auth.main.features.rbac.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Schema(name = "RoleResponse", description = "RBAC role definition with granted permission codes")
public record RoleResponse(
        @Schema(description = "Role UUID", example = "11111111-1111-1111-1111-111111111111", format = "uuid")
        UUID id,

        @Schema(description = "Unique role name", example = "OPERATIONS_MANAGER")
        String name,

        @Schema(description = "Role description", example = "Manages operational workflows", nullable = true)
        String description,

        @Schema(description = "True when this role is a protected system built-in", example = "false")
        boolean systemRole,

        @Schema(description = "Hierarchy level (1-999)", example = "100")
        int hierarchyLevel,

        @Schema(description = "Granted permission codes", example = "[\"auth:account:read\", \"employee:record:read\"]")
        Set<String> permissions,

        @Schema(description = "UTC creation timestamp", example = "2026-12-09T09:00:00Z")
        Instant createdAt,

        @Schema(description = "UTC last update timestamp", example = "2026-12-09T09:00:00Z")
        Instant updatedAt
) {
}
