package com.notification.main.features.notification.api.dto.response;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.infrastructure.persistence.entity.NotificationAttemptEntity;

import java.time.Instant;
import java.util.UUID;

public record NotificationAttemptResponse(
        UUID attemptId,
        int attemptNumber,
        String providerName,
        DeliveryStatus outcomeStatus,
        String providerReferenceId,
        FailureClassification failureClassification,
        String errorCode,
        String errorMessage,
        long latencyMs,
        Instant attemptedAt
) {
    public static NotificationAttemptResponse from(NotificationAttemptEntity entity) {
        return new NotificationAttemptResponse(
                entity.getId(),
                entity.getAttemptNumber(),
                entity.getProviderName(),
                entity.getOutcomeStatus(),
                entity.getProviderReferenceId(),
                entity.getFailureClassification(),
                entity.getErrorCode(),
                entity.getErrorMessage(),
                entity.getLatencyMs(),
                entity.getAttemptedAt()
        );
    }
}
