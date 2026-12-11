package com.auth.main.infrastructure.messaging;

import com.auth.main.infrastructure.config.AuthProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
public class OutboxPublisher {

    private static final int MAX_RETRIES = 5;

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectProvider<RabbitTemplate> rabbitTemplateProvider;
    private final AuthProperties authProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            ObjectProvider<RabbitTemplate> rabbitTemplateProvider,
            AuthProperties authProperties,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.rabbitTemplateProvider = rabbitTemplateProvider;
        this.authProperties = authProperties;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    /**
     * Loads due outbox records in a brief read transaction, performs RabbitMQ network I/O
     * outside database transactions, and records outcomes in short write transactions.
     */
    @Scheduled(fixedDelayString = "${app.auth.messaging.outbox-poll-interval-ms:5000}")
    public void publishPendingEvents() {
        if (!authProperties.getMessaging().isEnabled()) {
            return;
        }
        RabbitTemplate rabbitTemplate = rabbitTemplateProvider.getIfAvailable();
        if (rabbitTemplate == null) {
            return;
        }

        List<OutboxCandidate> batch = transactionTemplate.execute(tx ->
                outboxEventRepository.findBatchForDispatch(
                                OutboxStatus.PENDING,
                                clock.instant(),
                                PageRequest.of(0, authProperties.getMessaging().getOutboxBatchSize())
                        ).stream()
                        .map(e -> new OutboxCandidate(
                                e.getId(),
                                e.getEventType(),
                                e.getEventVersion(),
                                e.getRoutingKey(),
                                e.getCorrelationId(),
                                e.getPayload()
                        ))
                        .toList()
        );

        if (batch == null || batch.isEmpty()) {
            return;
        }

        String exchange = authProperties.getMessaging().getExchange();
        for (OutboxCandidate candidate : batch) {
            try {
                Message message = MessageBuilder
                        .withBody(candidate.payload().getBytes(StandardCharsets.UTF_8))
                        .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                        .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                        .setMessageId(candidate.id().toString())
                        .setCorrelationId(candidate.correlationId())
                        .setHeader("eventType", candidate.eventType())
                        .setHeader("eventVersion", candidate.eventVersion())
                        .build();

                rabbitTemplate.send(exchange, candidate.routingKey(), message);
                markPublished(candidate.id());
            } catch (Exception ex) {
                markFailedAttempt(candidate.id(), ex);
            }
        }
    }

    private void markPublished(UUID eventId) {
        transactionTemplate.executeWithoutResult(tx ->
                outboxEventRepository.findById(eventId).ifPresent(event -> {
                    event.setStatus(OutboxStatus.PUBLISHED);
                    event.setPublishedAt(clock.instant());
                    event.setLastError(null);
                })
        );
    }

    private void markFailedAttempt(UUID eventId, Exception ex) {
        transactionTemplate.executeWithoutResult(tx ->
                outboxEventRepository.findById(eventId).ifPresent(event -> {
                    int attempts = event.getRetryCount() + 1;
                    event.setRetryCount(attempts);
                    event.setLastError(truncate(ex.getMessage(), 480));
                    if (attempts >= MAX_RETRIES) {
                        event.setStatus(OutboxStatus.FAILED);
                        log.error("Outbox event {} permanently failed after {} attempts", event.getId(), attempts, ex);
                    } else {
                        long backoffSeconds = (long) Math.pow(2, attempts) * 5L;
                        event.setNextAttemptAt(clock.instant().plusSeconds(backoffSeconds));
                        log.warn("Outbox event {} dispatch failed (attempt {}): {}", event.getId(), attempts, ex.getMessage());
                    }
                })
        );
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    private record OutboxCandidate(
            UUID id,
            String eventType,
            int eventVersion,
            String routingKey,
            String correlationId,
            String payload
    ) {
    }
}
