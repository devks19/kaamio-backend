package com.auth.main.features.lifecycle.api.dto.response;

import com.auth.main.features.authentication.domain.enums.AccountStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "AccountStatusResponse", description = "Detailed account lifecycle and verification state")
public record AccountStatusResponse(
        @Schema(description = "Auth user UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,

        @Schema(description = "Account email address", example = "aarav.sharma@kaamio.com", format = "email")
        String email,

        @Schema(description = "Account lifecycle status", example = "ACTIVE")
        AccountStatus status,

        @Schema(description = "Whether the email address has been verified", example = "true")
        boolean emailVerified,

        @Schema(description = "UTC timestamp when email was verified", example = "2026-12-09T09:15:00Z", nullable = true)
        Instant emailVerifiedAt,

        @Schema(description = "UTC timestamp until login attempts are locked, if locked", nullable = true)
        Instant lockedUntil,

        @Schema(description = "Timestamp of last successful login", example = "2026-12-09T09:30:00Z", nullable = true)
        Instant lastLoginAt,

        @Schema(description = "Timestamp of last password change", example = "2026-12-09T09:10:00Z", nullable = true)
        Instant passwordChangedAt,

        @Schema(description = "Reason recorded for latest status change", nullable = true)
        String statusReason,

        @Schema(description = "Account creation timestamp", example = "2026-12-09T09:00:00Z")
        Instant createdAt,

        @Schema(description = "Account last-updated timestamp", example = "2026-12-09T09:30:00Z")
        Instant updatedAt
) {
}
