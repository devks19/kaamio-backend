package com.auth.main.features.rbac.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "PermissionResponse", description = "RBAC permission resource")
public record PermissionResponse(
        @Schema(description = "Permission UUID", example = "22222222-2222-2222-2222-222222222222", format = "uuid")
        UUID id,

        @Schema(description = "Unique permission code", example = "core:booking:create")
        String code,

        @Schema(description = "Protected resource name", example = "booking")
        String resource,

        @Schema(description = "Allowed action", example = "create")
        String action,

        @Schema(description = "Permission description", example = "Allows creating bookings", nullable = true)
        String description,

        @Schema(description = "True when this permission is a protected system built-in", example = "true")
        boolean systemPermission,

        @Schema(description = "UTC creation timestamp", example = "2026-12-09T09:00:00Z")
        Instant createdAt,

        @Schema(description = "UTC last update timestamp", example = "2026-12-09T09:00:00Z")
        Instant updatedAt
) {
}
