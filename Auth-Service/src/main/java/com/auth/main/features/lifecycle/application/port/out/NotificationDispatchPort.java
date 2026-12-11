package com.auth.main.features.lifecycle.application.port.out;

import java.time.Instant;
import java.util.UUID;

/**
 * Outbound port decoupling account verification/recovery workflows from the
 * downstream Notification Service transport (RabbitMQ in production, controlled stub in dev).
 */
public interface NotificationDispatchPort {

    void dispatchEmailVerification(UUID userId, String email, String rawToken, Instant expiresAt);

    void dispatchPasswordReset(UUID userId, String email, String rawToken, Instant expiresAt);
}
