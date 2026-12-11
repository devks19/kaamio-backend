package com.notification.main.features.delivery.infrastructure.adapter;

import com.notification.main.features.delivery.application.port.out.NotificationProviderPort;
import com.notification.main.features.notification.domain.enums.DeliveryStatus;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.shared.utility.SensitiveDataRedactor;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Production SMTP email adapter backed by Spring JavaMailSender and Resilience4j CircuitBreaker.
 * Reports SENT (relay accepted message), never falsely claiming inbox DELIVERED.
 */
@Component
@ConditionalOnProperty(name = "app.notification.providers.email.mode", havingValue = "smtp", matchIfMissing = true)
public class SmtpEmailProviderAdapter implements NotificationProviderPort {

    private static final String PROVIDER_NAME = "SMTP_MAIL";

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final NotificationProperties properties;
    private final CircuitBreaker circuitBreaker;

    public SmtpEmailProviderAdapter(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            NotificationProperties properties
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.properties = properties;
        this.circuitBreaker = CircuitBreaker.of("smtp-email-provider", CircuitBreakerConfig.custom()
                .failureRateThreshold(50)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(20))
                .ignoreExceptions(MailAuthenticationException.class, MailParseException.class, SendFailedException.class)
                .build());
    }

    @Override
    public boolean supports(NotificationChannel channel) {
        return channel == NotificationChannel.EMAIL;
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public ProviderSendResult send(ProviderSendCommand command) {
        long startNs = System.nanoTime();
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME,
                    FailureClassification.PERMANENT_BAD_REQUEST,
                    "SMTP_UNAVAILABLE",
                    "JavaMailSender bean is not configured for SMTP mode",
                    elapsedMs(startNs)
            );
        }

        try {
            String messageId = circuitBreaker.executeCallable(() -> {
                MimeMessage mime = mailSender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(mime, false, StandardCharsets.UTF_8.name());
                helper.setFrom(
                        properties.getProviders().getEmail().getFromAddress(),
                        properties.getProviders().getEmail().getFromName()
                );
                helper.setTo(command.recipientAddress());
                helper.setSubject(command.subject() != null ? command.subject() : "Kaamio Notification");
                helper.setText(command.body(), false);
                mime.setHeader("X-Notification-Ref", command.notificationReference());
                if (command.correlationId() != null) {
                    mime.setHeader("X-Correlation-Id", command.correlationId());
                }
                mailSender.send(mime);
                String generatedId = mime.getMessageID();
                return generatedId != null ? generatedId : command.notificationReference();
            });
            return ProviderSendResult.acceptedOrSent(DeliveryStatus.SENT, PROVIDER_NAME, messageId, elapsedMs(startNs));
        } catch (CallNotPermittedException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TRANSIENT, "CIRCUIT_OPEN",
                    "SMTP circuit breaker open; retry scheduled", elapsedMs(startNs)
            );
        } catch (MailAuthenticationException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.PERMANENT_AUTH_ERROR, "SMTP_AUTH_FAILED",
                    "SMTP authentication failed", elapsedMs(startNs)
            );
        } catch (MailParseException | SendFailedException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.PERMANENT_INVALID_RECIPIENT, "SMTP_RECIPIENT_REJECTED",
                    SensitiveDataRedactor.sanitizeErrorMessage(ex.getMessage(), 300), elapsedMs(startNs)
            );
        } catch (MailSendException ex) {
            boolean timeout = hasCause(ex, SocketTimeoutException.class);
            return ProviderSendResult.failure(
                    PROVIDER_NAME,
                    timeout ? FailureClassification.TIMEOUT : FailureClassification.TRANSIENT,
                    timeout ? "SMTP_TIMEOUT" : "SMTP_SEND_ERROR",
                    SensitiveDataRedactor.sanitizeErrorMessage(ex.getMessage(), 300),
                    elapsedMs(startNs)
            );
        } catch (MessagingException ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.PERMANENT_BAD_REQUEST, "SMTP_MESSAGE_INVALID",
                    SensitiveDataRedactor.sanitizeErrorMessage(ex.getMessage(), 300), elapsedMs(startNs)
            );
        } catch (Exception ex) {
            return ProviderSendResult.failure(
                    PROVIDER_NAME, FailureClassification.TRANSIENT, "SMTP_ERROR",
                    SensitiveDataRedactor.sanitizeErrorMessage(ex.getMessage(), 300), elapsedMs(startNs)
            );
        }
    }

    private boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        Throwable curr = t;
        while (curr != null) {
            if (type.isInstance(curr)) {
                return true;
            }
            curr = curr.getCause();
        }
        return false;
    }

    private long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
