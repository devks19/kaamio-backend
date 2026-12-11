package com.user.main.features.contact.api.dto.response;

import com.user.main.features.contact.domain.enums.DigestFrequency;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "UserPreferencesResponse", description = "User locale, notification, and privacy preferences")
public record UserPreferencesResponse(
        @Schema(description = "User UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,
        @Schema(description = "BCP-47 language tag", example = "en-IN")
        String preferredLanguage,
        @Schema(description = "IANA timezone", example = "Asia/Kolkata")
        String timezone,
        @Schema(description = "3-letter ISO currency code", example = "INR")
        String currencyCode,
        @Schema(description = "Email notifications enabled flag", example = "true")
        boolean emailNotificationsEnabled,
        @Schema(description = "SMS notifications enabled flag", example = "true")
        boolean smsNotificationsEnabled,
        @Schema(description = "Push notifications enabled flag", example = "true")
        boolean pushNotificationsEnabled,
        @Schema(description = "Marketing opt-in status", example = "false")
        boolean marketingOptIn,
        @Schema(description = "Notification digest cadence", example = "IMMEDIATE")
        DigestFrequency digestFrequency,
        @Schema(description = "Expose email on public profile", example = "false")
        boolean showEmailPublicly,
        @Schema(description = "Expose phone on public profile", example = "false")
        boolean showPhonePublicly,
        @Schema(description = "Optimistic locking version", example = "1")
        long version,
        @Schema(description = "UTC last update timestamp", example = "2026-12-09T10:00:00Z")
        Instant updatedAt
) {
}
