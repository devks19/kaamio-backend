package com.user.main.features.profile.api.dto.response;

import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileStatus;
import com.user.main.features.profile.domain.enums.ProfileVisibility;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Schema(name = "UserProfileResponse", description = "Complete user profile details including Auth lifecycle synchronization status")
public record UserProfileResponse(
        @Schema(description = "User UUID (shared with Auth Service)", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,
        @Schema(description = "Primary account email", example = "aarav.sharma@kaamio.com", format = "email")
        String email,
        @Schema(description = "First name", example = "Aarav")
        String firstName,
        @Schema(description = "Last name", example = "Sharma")
        String lastName,
        @Schema(description = "Display name", example = "Aarav S.")
        String displayName,
        @Schema(description = "Date of birth", example = "1994-05-14", format = "date", nullable = true)
        LocalDate dateOfBirth,
        @Schema(description = "Avatar URL", nullable = true)
        String avatarUrl,
        @Schema(description = "Personal bio", nullable = true)
        String bio,
        @Schema(description = "Synced Auth account lifecycle status", example = "ACTIVE")
        AccountLifecycleState accountStatus,
        @Schema(description = "Email verified state replicated from Auth Service", example = "true")
        boolean emailVerified,
        @Schema(description = "User profile domain status", example = "ACTIVE")
        ProfileStatus profileStatus,
        @Schema(description = "Whether mandatory profile attributes are filled", example = "true")
        boolean profileCompleted,
        @Schema(description = "Profile completion percentage (0-100)", example = "85")
        int completionPercentage,
        @Schema(description = "Visibility level", example = "AUTHENTICATED_USERS")
        ProfileVisibility visibility,
        @Schema(description = "Optimistic locking version", example = "1")
        long version,
        @Schema(description = "UTC creation timestamp", example = "2026-12-09T09:00:00Z")
        Instant createdAt,
        @Schema(description = "UTC last update timestamp", example = "2026-12-09T10:00:00Z")
        Instant updatedAt
) {
}
