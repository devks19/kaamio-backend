package com.notification.main.features.preference.api.dto.request;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdatePreferenceItemRequest(
        @NotNull(message = "channel is required")
        NotificationChannel channel,

        @NotNull(message = "category is required")
        NotificationCategory category,

        @NotNull(message = "enabled is required")
        Boolean enabled,

        Boolean optedOut,

        @Size(max = 64)
        String consentSource
) {
}
