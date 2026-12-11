package com.user.main.features.profile.api.dto.request;

import com.user.main.features.profile.domain.enums.ProfileVisibility;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

@Schema(name = "CreateUserProfileRequest", description = "Initial profile payload for creating a user profile")
public record CreateUserProfileRequest(
        @Schema(description = "Given name", example = "Aarav", maxLength = 80, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "First name is required")
        @Size(max = 80, message = "First name must not exceed 80 characters")
        String firstName,

        @Schema(description = "Family name", example = "Sharma", maxLength = 80, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Last name is required")
        @Size(max = 80, message = "Last name must not exceed 80 characters")
        String lastName,

        @Schema(description = "Public display name", example = "Aarav S.", maxLength = 120, nullable = true)
        @Size(max = 120, message = "Display name must not exceed 120 characters")
        String displayName,

        @Schema(description = "Date of birth (ISO-8601 date in the past)", example = "1994-05-14", format = "date", nullable = true)
        @Past(message = "Date of birth must be in the past")
        LocalDate dateOfBirth,

        @Schema(description = "Profile avatar image URL", example = "https://cdn.kaamio.com/avatars/aarav.png", maxLength = 512, nullable = true)
        @Size(max = 512, message = "Avatar URL must not exceed 512 characters")
        @Pattern(regexp = "^(|https?://.+)$", message = "Avatar URL must start with http:// or https://")
        String avatarUrl,

        @Schema(description = "Short personal biography", example = "Homeowner in Indiranagar", maxLength = 500, nullable = true)
        @Size(max = 500, message = "Bio must not exceed 500 characters")
        String bio,

        @Schema(description = "Profile visibility setting", example = "AUTHENTICATED_USERS", nullable = true)
        ProfileVisibility visibility
) {
}
