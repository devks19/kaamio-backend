package com.notification.main.features.delivery.application.port.out;

import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.enums.NotificationChannel;

import java.util.UUID;

public interface NotificationProviderPort {

    boolean supports(NotificationChannel channel);

    String providerName();

    ProviderSendResult send(ProviderSendCommand command);

    record ProviderSendCommand(
            UUID notificationId,
            String notificationReference,
            String recipientAddress,
            NotificationChannel channel,
            String subject,
            String body,
            String correlationId
    ) {
    }

    record ProviderSendResult(
            boolean succeeded,
            DeliveryStatus status,
            String providerName,
            String providerReferenceId,
            FailureClassification failureClassification,
            String errorCode,
            String errorMessage,
            long latencyMs
    ) {
        public static ProviderSendResult acceptedOrSent(
                DeliveryStatus status,
                String providerName,
                String providerReferenceId,
                long latencyMs
        ) {
            return new ProviderSendResult(
                    true,
                    status,
                    providerName,
                    providerReferenceId,
                    FailureClassification.NONE,
                    null,
                    null,
                    latencyMs
            );
        }

        public static ProviderSendResult failure(
                String providerName,
                FailureClassification classification,
                String errorCode,
                String errorMessage,
                long latencyMs
        ) {
            return new ProviderSendResult(
                    false,
                    DeliveryStatus.FAILED,
                    providerName,
                    null,
                    classification,
                    errorCode,
                    errorMessage,
                    latencyMs
            );
        }
    }
}
