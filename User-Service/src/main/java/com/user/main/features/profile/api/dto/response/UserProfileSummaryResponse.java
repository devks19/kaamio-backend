package com.user.main.features.profile.api.dto.response;

import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileStatus;
import com.user.main.features.profile.domain.enums.ProfileVisibility;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "UserProfileSummaryResponse", description = "Paginated summary representation of a user profile")
public record UserProfileSummaryResponse(
        @Schema(description = "User UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,
        @Schema(description = "Primary email", example = "aarav.sharma@kaamio.com", format = "email")
        String email,
        @Schema(description = "First name", example = "Aarav")
        String firstName,
        @Schema(description = "Last name", example = "Sharma")
        String lastName,
        @Schema(description = "Display name", example = "Aarav S.")
        String displayName,
        @Schema(description = "Synced Auth lifecycle status", example = "ACTIVE")
        AccountLifecycleState accountStatus,
        @Schema(description = "Email verified flag", example = "true")
        boolean emailVerified,
        @Schema(description = "Profile status", example = "ACTIVE")
        ProfileStatus profileStatus,
        @Schema(description = "Completion flag", example = "true")
        boolean profileCompleted,
        @Schema(description = "Completion percentage", example = "85")
        int completionPercentage,
        @Schema(description = "Profile visibility", example = "AUTHENTICATED_USERS")
        ProfileVisibility visibility,
        @Schema(description = "UTC creation timestamp", example = "2026-12-09T09:00:00Z")
        Instant createdAt,
        @Schema(description = "UTC last update timestamp", example = "2026-12-09T10:00:00Z")
        Instant updatedAt
) {
}
