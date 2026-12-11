package com.user.main.features.profile.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.user.main.features.profile.domain.enums.ProfileVisibility;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(name = "PublicUserProfileResponse", description = "Visibility-filtered public view of a user profile")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PublicUserProfileResponse(
        @Schema(description = "User UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,
        @Schema(description = "Public display name", example = "Aarav S.")
        String displayName,
        @Schema(description = "Avatar URL", nullable = true)
        String avatarUrl,
        @Schema(description = "Public bio", nullable = true)
        String bio,
        @Schema(description = "Exposed email if opted in", nullable = true)
        String email,
        @Schema(description = "Exposed phone if opted in", nullable = true)
        String phone,
        @Schema(description = "Configured profile visibility level", example = "PUBLIC")
        ProfileVisibility visibility
) {
}
