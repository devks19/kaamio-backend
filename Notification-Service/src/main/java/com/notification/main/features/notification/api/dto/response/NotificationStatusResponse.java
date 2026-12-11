package com.notification.main.features.notification.api.dto.response;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationEntity;

import java.time.Instant;
import java.util.UUID;

public record NotificationStatusResponse(
        UUID notificationId,
        String notificationReference,
        NotificationChannel channel,
        DeliveryStatus status,
        int attemptCount,
        int maxAttempts,
        String providerName,
        String providerReferenceId,
        Instant scheduledAt,
        Instant expiresAt,
        Instant lastAttemptAt,
        Instant nextRetryAt,
        Instant deliveredAt,
        String failureCode,
        String failureReason,
        Instant updatedAt
) {
    public static NotificationStatusResponse from(NotificationEntity entity) {
        return new NotificationStatusResponse(
                entity.getId(),
                entity.getNotificationReference(),
                entity.getChannel(),
                entity.getStatus(),
                entity.getAttemptCount(),
                entity.getMaxAttempts(),
                entity.getProviderName(),
                entity.getProviderReferenceId(),
                entity.getScheduledAt(),
                entity.getExpiresAt(),
                entity.getLastAttemptAt(),
                entity.getNextRetryAt(),
                entity.getDeliveredAt(),
                entity.getFailureCode(),
                entity.getFailureReason(),
                entity.getUpdatedAt()
        );
    }
}
