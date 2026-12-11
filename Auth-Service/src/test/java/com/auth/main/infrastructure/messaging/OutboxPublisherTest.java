package com.auth.main.infrastructure.messaging;

import com.auth.main.features.lifecycle.infrastructure.messaging.OutboxNotificationDispatchAdapter;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.shared.constants.MessagingConstants;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxPublisherTest {

    @SuppressWarnings("unchecked")
    @Test
    void publishesPendingEventsAndMarksPublishedOrRetriesWithBackoff() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        ObjectProvider<RabbitTemplate> rabbitProvider = mock(ObjectProvider.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);

        AuthProperties props = new AuthProperties();
        props.getMessaging().setEnabled(true);
        props.getMessaging().setExchange("kaamio.auth.events");

        Instant now = Instant.parse("2026-12-08T12:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);

        OutboxEventEntity okEvent = new OutboxEventEntity();
        okEvent.setId(UUID.randomUUID());
        okEvent.setEventType(MessagingConstants.EVENT_EMAIL_VERIFICATION_REQUESTED);
        okEvent.setEventVersion(1);
        okEvent.setRoutingKey(MessagingConstants.ROUTING_EMAIL_VERIFICATION);
        okEvent.setCorrelationId("trace-1");
        okEvent.setPayload("{\"userId\":\"123\"}");
        okEvent.setStatus(OutboxStatus.PENDING);
        okEvent.setRetryCount(0);

        OutboxEventEntity failingEvent = new OutboxEventEntity();
        failingEvent.setId(UUID.randomUUID());
        failingEvent.setEventType(MessagingConstants.EVENT_PASSWORD_RESET_REQUESTED);
        failingEvent.setEventVersion(1);
        failingEvent.setRoutingKey(MessagingConstants.ROUTING_PASSWORD_RESET);
        failingEvent.setCorrelationId("trace-2");
        failingEvent.setPayload("{\"userId\":\"456\"}");
        failingEvent.setStatus(OutboxStatus.PENDING);
        failingEvent.setRetryCount(0);

        when(repo.findBatchForDispatch(eq(OutboxStatus.PENDING), eq(now), any(Pageable.class)))
                .thenReturn(List.of(okEvent, failingEvent));
        when(repo.findById(okEvent.getId())).thenReturn(Optional.of(okEvent));
        when(repo.findById(failingEvent.getId())).thenReturn(Optional.of(failingEvent));

        AtomicInteger activeTxDepth = new AtomicInteger();
        TransactionTemplate txTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                activeTxDepth.incrementAndGet();
                try {
                    return action.doInTransaction(new SimpleTransactionStatus());
                } finally {
                    activeTxDepth.decrementAndGet();
                }
            }

            @Override
            public void executeWithoutResult(Consumer<TransactionStatus> action) {
                activeTxDepth.incrementAndGet();
                try {
                    action.accept(new SimpleTransactionStatus());
                } finally {
                    activeTxDepth.decrementAndGet();
                }
            }
        };

        doAnswer(inv -> {
            assertEquals(0, activeTxDepth.get(), "RabbitMQ dispatch must execute outside DB transactions");
            return null;
        }).when(rabbitTemplate).send(eq("kaamio.auth.events"), eq(MessagingConstants.ROUTING_EMAIL_VERIFICATION), any(Message.class));

        doThrow(new RuntimeException("Broker unavailable"))
                .when(rabbitTemplate)
                .send(eq("kaamio.auth.events"), eq(MessagingConstants.ROUTING_PASSWORD_RESET), any(Message.class));

        OutboxPublisher publisher = new OutboxPublisher(repo, rabbitProvider, props, txTemplate, clock);
        publisher.publishPendingEvents();

        assertEquals(OutboxStatus.PUBLISHED, okEvent.getStatus());
        assertEquals(now, okEvent.getPublishedAt());

        assertEquals(OutboxStatus.PENDING, failingEvent.getStatus());
        assertEquals(1, failingEvent.getRetryCount());
        assertTrue(failingEvent.getNextAttemptAt().isAfter(now));
        assertNotNull(failingEvent.getLastError());

        // Verify OutboxNotificationDispatchAdapter delegates cleanly to OutboxService
        OutboxService outboxService = new OutboxService(repo, new ObjectMapper(), clock);
        OutboxNotificationDispatchAdapter adapter = new OutboxNotificationDispatchAdapter(outboxService);
        UUID userId = UUID.randomUUID();
        adapter.dispatchEmailVerification(userId, "u@kaamio.test", "raw-tok", now.plusSeconds(3600));

        ArgumentCaptor<OutboxEventEntity> savedCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repo).save(savedCaptor.capture());
        assertEquals(MessagingConstants.ROUTING_EMAIL_VERIFICATION, savedCaptor.getValue().getRoutingKey());
        assertEquals(userId, savedCaptor.getValue().getAggregateId());
    }

    @SuppressWarnings("unchecked")
    @Test
    void marksOutboxEventFailedAfterMaxRetriesAndPreservesCorrelationHeaders() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        ObjectProvider<RabbitTemplate> rabbitProvider = mock(ObjectProvider.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);

        AuthProperties props = new AuthProperties();
        props.getMessaging().setEnabled(true);
        props.getMessaging().setExchange("kaamio.auth.events");

        Instant now = Instant.parse("2026-12-09T10:30:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);

        OutboxEventEntity exhausted = new OutboxEventEntity();
        exhausted.setId(UUID.randomUUID());
        exhausted.setEventType(MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED);
        exhausted.setEventVersion(1);
        exhausted.setRoutingKey(MessagingConstants.ROUTING_ACCOUNT_STATUS_CHANGED);
        exhausted.setCorrelationId("trace-exhaust-1");
        exhausted.setPayload("{\"userId\":\"123\",\"newStatus\":\"SUSPENDED\"}");
        exhausted.setStatus(OutboxStatus.PENDING);
        exhausted.setRetryCount(4);

        when(repo.findBatchForDispatch(eq(OutboxStatus.PENDING), eq(now), any(Pageable.class)))
                .thenReturn(List.of(exhausted));
        when(repo.findById(exhausted.getId())).thenReturn(Optional.of(exhausted));
        doThrow(new RuntimeException("Broker permanently unreachable"))
                .when(rabbitTemplate)
                .send(eq("kaamio.auth.events"), eq(MessagingConstants.ROUTING_ACCOUNT_STATUS_CHANGED), any(Message.class));

        TransactionTemplate txTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(new SimpleTransactionStatus());
            }

            @Override
            public void executeWithoutResult(Consumer<TransactionStatus> action) {
                action.accept(new SimpleTransactionStatus());
            }
        };

        OutboxPublisher publisher = new OutboxPublisher(repo, rabbitProvider, props, txTemplate, clock);
        publisher.publishPendingEvents();

        ArgumentCaptor<Message> msgCaptor = ArgumentCaptor.forClass(Message.class);
        verify(rabbitTemplate).send(eq("kaamio.auth.events"), eq(MessagingConstants.ROUTING_ACCOUNT_STATUS_CHANGED), msgCaptor.capture());
        assertEquals(exhausted.getId().toString(), msgCaptor.getValue().getMessageProperties().getMessageId());
        assertEquals("trace-exhaust-1", msgCaptor.getValue().getMessageProperties().getCorrelationId());
        assertEquals(OutboxStatus.FAILED, exhausted.getStatus());
        assertEquals(5, exhausted.getRetryCount());
    }
}
