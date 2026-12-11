package com.user.main.features.profile.api.dto.request;

import com.user.main.features.profile.domain.enums.ProfileVisibility;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

@Schema(name = "UpdateUserProfileRequest", description = "Full replacement payload for user profile")
public record UpdateUserProfileRequest(
        @Schema(description = "First name", example = "Aarav", maxLength = 80, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "First name is required")
        @Size(max = 80, message = "First name must not exceed 80 characters")
        String firstName,

        @Schema(description = "Last name", example = "Sharma", maxLength = 80, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Last name is required")
        @Size(max = 80, message = "Last name must not exceed 80 characters")
        String lastName,

        @Schema(description = "Display name", example = "Aarav Sharma", maxLength = 120, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Display name is required")
        @Size(max = 120, message = "Display name must not exceed 120 characters")
        String displayName,

        @Schema(description = "Date of birth", example = "1994-05-14", format = "date", nullable = true)
        @Past(message = "Date of birth must be in the past")
        LocalDate dateOfBirth,

        @Schema(description = "Avatar URL", example = "https://cdn.kaamio.com/avatars/aarav.png", maxLength = 512, nullable = true)
        @Size(max = 512, message = "Avatar URL must not exceed 512 characters")
        @Pattern(regexp = "^(|https?://.+)$", message = "Avatar URL must start with http:// or https://")
        String avatarUrl,

        @Schema(description = "Short bio", maxLength = 500, nullable = true)
        @Size(max = 500, message = "Bio must not exceed 500 characters")
        String bio,

        @Schema(description = "Profile visibility policy", example = "AUTHENTICATED_USERS", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Visibility is required")
        ProfileVisibility visibility,

        @Schema(description = "Expected optimistic locking version", example = "1", nullable = true)
        Long expectedVersion
) {
}
