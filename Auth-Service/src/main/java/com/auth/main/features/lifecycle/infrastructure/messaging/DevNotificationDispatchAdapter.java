package com.auth.main.features.lifecycle.infrastructure.messaging;

import com.auth.main.features.lifecycle.application.port.out.NotificationDispatchPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Controlled development adapter used when RabbitMQ messaging is disabled.
 * Logs only non-sensitive metadata and never logs raw verification/reset tokens.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.auth.messaging.enabled", havingValue = "false", matchIfMissing = true)
public class DevNotificationDispatchAdapter implements NotificationDispatchPort {

    @Override
    public void dispatchEmailVerification(UUID userId, String email, String rawToken, Instant expiresAt) {
        log.info("Dev notification dispatch [EMAIL_VERIFICATION] userId={} email={} expiresAt={}",
                userId, maskEmail(email), expiresAt);
    }

    @Override
    public void dispatchPasswordReset(UUID userId, String email, String rawToken, Instant expiresAt) {
        log.info("Dev notification dispatch [PASSWORD_RESET] userId={} email={} expiresAt={}",
                userId, maskEmail(email), expiresAt);
    }

    private String maskEmail(String email) {
        if (email == null) {
            return "***";
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 1) {
            return "***" + (atIndex >= 0 ? email.substring(atIndex) : "");
        }
        return email.charAt(0) + "***" + email.substring(atIndex);
    }
}
