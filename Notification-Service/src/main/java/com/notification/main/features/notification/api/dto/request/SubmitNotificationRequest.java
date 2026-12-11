package com.notification.main.features.notification.api.dto.request;

import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.domain.enums.RecipientType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record SubmitNotificationRequest(
        UUID recipientUserId,

        RecipientType recipientType,

        @Size(max = 255)
        String destination,

        @NotNull(message = "channel is required")
        NotificationChannel channel,

        @NotNull(message = "category is required")
        NotificationCategory category,

        Boolean mandatory,

        @Size(max = 64)
        String templateCode,

        Map<String, Object> variables,

        @Size(max = 255)
        String subject,

        String body,

        Instant scheduledAt,

        Instant expiresAt
) {
}
