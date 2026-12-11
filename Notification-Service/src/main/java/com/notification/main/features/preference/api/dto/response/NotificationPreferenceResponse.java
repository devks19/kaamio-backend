package com.notification.main.features.preference.api.dto.response;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record NotificationPreferenceResponse(
        NotificationChannel channel,
        NotificationCategory category,
        boolean enabled,
        boolean optedOut,
        boolean mandatory,
        boolean defaulted,
        String consentSource,
        Instant updatedAt
) {
    public record UserPreferenceMatrixResponse(
            UUID ownerUserId,
            List<NotificationPreferenceResponse> preferences
    ) {
    }
}
