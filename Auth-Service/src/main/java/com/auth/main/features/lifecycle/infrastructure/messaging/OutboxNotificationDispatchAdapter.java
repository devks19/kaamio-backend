package com.auth.main.features.lifecycle.infrastructure.messaging;

import com.auth.main.features.lifecycle.application.port.out.NotificationDispatchPort;
import com.auth.main.infrastructure.messaging.OutboxService;
import com.auth.main.shared.constants.MessagingConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "app.auth.messaging.enabled", havingValue = "true")
@RequiredArgsConstructor
public class OutboxNotificationDispatchAdapter implements NotificationDispatchPort {

    private final OutboxService outboxService;

    @Override
    public void dispatchEmailVerification(UUID userId, String email, String rawToken, Instant expiresAt) {
        outboxService.enqueue(
                "AuthUser",
                userId,
                MessagingConstants.EVENT_EMAIL_VERIFICATION_REQUESTED,
                MessagingConstants.ROUTING_EMAIL_VERIFICATION,
                Map.of(
                        "userId", userId,
                        "email", email,
                        "token", rawToken,
                        "expiresAt", expiresAt
                )
        );
    }

    @Override
    public void dispatchPasswordReset(UUID userId, String email, String rawToken, Instant expiresAt) {
        outboxService.enqueue(
                "AuthUser",
                userId,
                MessagingConstants.EVENT_PASSWORD_RESET_REQUESTED,
                MessagingConstants.ROUTING_PASSWORD_RESET,
                Map.of(
                        "userId", userId,
                        "email", email,
                        "token", rawToken,
                        "expiresAt", expiresAt
                )
        );
    }
}
