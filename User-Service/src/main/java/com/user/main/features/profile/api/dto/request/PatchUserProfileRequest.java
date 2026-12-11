package com.user.main.features.profile.api.dto.request;

import com.user.main.features.profile.domain.enums.ProfileVisibility;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

@Schema(name = "PatchUserProfileRequest", description = "Partial update payload for user profile fields")
public record PatchUserProfileRequest(
        @Schema(description = "Updated first name", example = "Aarav", maxLength = 80, nullable = true)
        @Size(min = 1, max = 80, message = "First name must be between 1 and 80 characters")
        String firstName,

        @Schema(description = "Updated last name", example = "Sharma", maxLength = 80, nullable = true)
        @Size(min = 1, max = 80, message = "Last name must be between 1 and 80 characters")
        String lastName,

        @Schema(description = "Updated display name", example = "Aarav S.", maxLength = 120, nullable = true)
        @Size(min = 1, max = 120, message = "Display name must be between 1 and 120 characters")
        String displayName,

        @Schema(description = "Date of birth", example = "1994-05-14", format = "date", nullable = true)
        @Past(message = "Date of birth must be in the past")
        LocalDate dateOfBirth,

        @Schema(description = "Profile avatar image URL", example = "https://cdn.kaamio.com/avatars/aarav.png", maxLength = 512, nullable = true)
        @Size(max = 512, message = "Avatar URL must not exceed 512 characters")
        @Pattern(regexp = "^(|https?://.+)$", message = "Avatar URL must start with http:// or https://")
        String avatarUrl,

        @Schema(description = "Personal biography", maxLength = 500, nullable = true)
        @Size(max = 500, message = "Bio must not exceed 500 characters")
        String bio,

        @Schema(description = "Visibility level", example = "PUBLIC", nullable = true)
        ProfileVisibility visibility,

        @Schema(description = "Expected optimistic locking version", example = "1", nullable = true)
        Long expectedVersion
) {
}
