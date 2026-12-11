package com.user.main.features.contact.api.dto.request;

import com.user.main.features.contact.domain.enums.DigestFrequency;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(name = "PatchUserPreferencesRequest", description = "Partial update payload for user locale, notification channel, and visibility preferences")
public record PatchUserPreferencesRequest(
        @Schema(description = "BCP-47 preferred language tag", example = "en-IN", nullable = true)
        @Pattern(regexp = "^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$", message = "Language must be a valid BCP-47 language tag")
        String preferredLanguage,

        @Schema(description = "IANA timezone identifier", example = "Asia/Kolkata", maxLength = 64, nullable = true)
        @Size(min = 1, max = 64, message = "Timezone must be between 1 and 64 characters")
        String timezone,

        @Schema(description = "3-letter ISO-4217 currency code", example = "INR", nullable = true)
        @Pattern(regexp = "^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code")
        String currencyCode,

        @Schema(description = "Enable email notifications", example = "true", nullable = true)
        Boolean emailNotificationsEnabled,
        @Schema(description = "Enable SMS notifications", example = "true", nullable = true)
        Boolean smsNotificationsEnabled,
        @Schema(description = "Enable push notifications", example = "false", nullable = true)
        Boolean pushNotificationsEnabled,
        @Schema(description = "Consent to marketing notifications", example = "false", nullable = true)
        Boolean marketingOptIn,
        @Schema(description = "Notification digest cadence", example = "DAILY", nullable = true)
        DigestFrequency digestFrequency,
        @Schema(description = "Display email on public profile", example = "false", nullable = true)
        Boolean showEmailPublicly,
        @Schema(description = "Display phone on public profile", example = "false", nullable = true)
        Boolean showPhonePublicly,
        @Schema(description = "Expected optimistic locking entity version", example = "2", nullable = true)
        Long expectedVersion
) {
}
