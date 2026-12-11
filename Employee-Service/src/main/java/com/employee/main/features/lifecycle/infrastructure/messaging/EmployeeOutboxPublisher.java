package com.employee.main.features.lifecycle.infrastructure.messaging;

import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import com.employee.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.employee.main.infrastructure.config.EmployeeProperties;
import lombok.RequiredArgsConstructor;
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
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class EmployeeOutboxPublisher {

    private static final int MAX_RETRIES = 5;

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectProvider<RabbitTemplate> rabbitTemplateProvider;
    private final EmployeeProperties employeeProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Fetches due outbox records in a brief read transaction, performs RabbitMQ network I/O
     * OUTSIDE database transactions, then updates publication status in short write transactions.
     */
    @Scheduled(fixedDelayString = "${app.employee.messaging.outbox-poll-interval-ms:5000}")
    public void publishPendingEvents() {
        if (!employeeProperties.getMessaging().isEnabled()) {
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
                                PageRequest.of(0, employeeProperties.getMessaging().getOutboxBatchSize())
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

        String exchange = employeeProperties.getMessaging().getEmployeeExchange();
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
                        log.error("Employee outbox event {} permanently failed after {} attempts", event.getId(), attempts, ex);
                    } else {
                        long backoffSeconds = (long) Math.pow(2, attempts) * 5L;
                        event.setNextAttemptAt(clock.instant().plusSeconds(backoffSeconds));
                        log.warn("Employee outbox event {} dispatch failed (attempt {}): {}",
                                event.getId(), attempts, ex.getMessage());
                    }
                })
        );
    }

    private String truncate(String message, int maxLength) {
        if (message == null || message.length() <= maxLength) {
            return message;
        }
        return message.substring(0, maxLength);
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
