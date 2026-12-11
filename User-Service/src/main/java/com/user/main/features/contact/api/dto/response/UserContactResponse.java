package com.user.main.features.contact.api.dto.response;

import com.user.main.features.contact.domain.enums.ContactChannel;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

@Schema(name = "UserContactResponse", description = "User contact details and preferred channel")
public record UserContactResponse(
        @Schema(description = "User UUID", example = "550e8400-e29b-41d4-a716-446655440000", format = "uuid")
        UUID userId,
        @Schema(description = "Primary account email synced from Auth Service", example = "aarav.sharma@kaamio.com", format = "email")
        String primaryEmail,
        @Schema(description = "Primary phone in E.164 format", example = "+919876543210", nullable = true)
        String primaryPhone,
        @Schema(description = "Secondary recovery/contact email", example = "backup.aarav@kaamio.com", format = "email", nullable = true)
        String secondaryEmail,
        @Schema(description = "Secondary phone in E.164 format", nullable = true)
        String secondaryPhone,
        @Schema(description = "Preferred communication channel", example = "EMAIL")
        ContactChannel preferredContactChannel,
        @Schema(description = "City", example = "Bengaluru", nullable = true)
        String city,
        @Schema(description = "State or region", example = "Karnataka", nullable = true)
        String stateRegion,
        @Schema(description = "2-letter ISO country code", example = "IN", nullable = true)
        String countryCode,
        @Schema(description = "Postal or PIN code", example = "560001", nullable = true)
        String postalCode,
        @Schema(description = "Optimistic locking version", example = "1")
        long version,
        @Schema(description = "UTC last update timestamp", example = "2026-12-09T10:00:00Z")
        Instant updatedAt
) {
}
