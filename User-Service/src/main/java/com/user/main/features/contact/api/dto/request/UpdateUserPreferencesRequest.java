package com.user.main.features.contact.api.dto.request;

import com.user.main.features.contact.domain.enums.DigestFrequency;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "UpdateUserPreferencesRequest", description = "Full replacement payload for user preferences")
public record UpdateUserPreferencesRequest(
        @Schema(description = "BCP-47 preferred language tag", example = "en-IN", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Preferred language is required")
        @Pattern(regexp = "^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$", message = "Language must be a valid BCP-47 language tag")
        String preferredLanguage,

        @Schema(description = "IANA timezone identifier", example = "Asia/Kolkata", maxLength = 64, requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Timezone is required")
        @Size(max = 64, message = "Timezone must not exceed 64 characters")
        String timezone,

        @Schema(description = "3-letter ISO-4217 currency code", example = "INR", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Currency code is required")
        @Pattern(regexp = "^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code")
        String currencyCode,

        @Schema(description = "Enable email notifications", example = "true")
        boolean emailNotificationsEnabled,
        @Schema(description = "Enable SMS notifications", example = "true")
        boolean smsNotificationsEnabled,
        @Schema(description = "Enable push notifications", example = "true")
        boolean pushNotificationsEnabled,
        @Schema(description = "Consent to marketing notifications", example = "false")
        boolean marketingOptIn,

        @Schema(description = "Notification digest cadence", example = "IMMEDIATE", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "Digest frequency is required")
        DigestFrequency digestFrequency,

        @Schema(description = "Display email on public profile", example = "false")
        boolean showEmailPublicly,
        @Schema(description = "Display phone on public profile", example = "false")
        boolean showPhonePublicly,
        @Schema(description = "Expected optimistic locking version", example = "1", nullable = true)
        Long expectedVersion
) {
}
