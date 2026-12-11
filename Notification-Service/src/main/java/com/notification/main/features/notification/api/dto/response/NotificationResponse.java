package com.notification.main.features.notification.api.dto.response;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.NotificationCategory;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.features.notification.domain.enums.RecipientType;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationEntity;
import com.notification.main.shared.utility.SensitiveDataRedactor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record NotificationResponse(
        UUID notificationId,
        String notificationReference,
        String eventId,
        UUID recipientUserId,
        RecipientType recipientType,
        String maskedRecipientAddress,
        NotificationChannel channel,
        NotificationCategory category,
        boolean mandatory,
        UUID templateId,
        String templateCode,
        Integer templateVersion,
        String renderedSubject,
        String renderedBodyPreview,
        DeliveryStatus status,
        String providerName,
        String providerReferenceId,
        int attemptCount,
        int maxAttempts,
        Instant scheduledAt,
        Instant expiresAt,
        Instant lastAttemptAt,
        Instant nextRetryAt,
        Instant deliveredAt,
        String failureCode,
        String failureReason,
        String correlationId,
        Instant createdAt,
        Instant updatedAt,
        List<NotificationAttemptResponse> attempts
) {
    public static NotificationResponse summary(NotificationEntity entity) {
        return from(entity, false, List.of());
    }

    public static NotificationResponse detailed(NotificationEntity entity, List<NotificationAttemptResponse> attempts) {
        return from(entity, true, attempts);
    }

    private static NotificationResponse from(
            NotificationEntity entity,
            boolean includeBody,
            List<NotificationAttemptResponse> attempts
    ) {
        String safeBody = null;
        if (includeBody) {
            safeBody = entity.getCategory() == NotificationCategory.SECURITY
                    ? "[REDACTED_SECURITY_CONTENT]"
                    : entity.getRenderedBody();
        }
        return new NotificationResponse(
                entity.getId(),
                entity.getNotificationReference(),
                entity.getEventId(),
                entity.getRecipientUserId(),
                entity.getRecipientType(),
                SensitiveDataRedactor.maskAddress(entity.getRecipientAddress()),
                entity.getChannel(),
                entity.getCategory(),
                entity.isMandatory(),
                entity.getTemplateId(),
                entity.getTemplateCode(),
                entity.getTemplateVersion(),
                entity.getRenderedSubject(),
                safeBody,
                entity.getStatus(),
                entity.getProviderName(),
                entity.getProviderReferenceId(),
                entity.getAttemptCount(),
                entity.getMaxAttempts(),
                entity.getScheduledAt(),
                entity.getExpiresAt(),
                entity.getLastAttemptAt(),
                entity.getNextRetryAt(),
                entity.getDeliveredAt(),
                entity.getFailureCode(),
                entity.getFailureReason(),
                entity.getCorrelationId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                attempts != null ? attempts : List.of()
        );
    }
}
