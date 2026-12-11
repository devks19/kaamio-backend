package com.user.main.features.lifecycle.infrastructure.messaging;

import com.user.main.features.lifecycle.application.service.AuthLifecycleEventHandlerService;
import com.user.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.user.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import com.user.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.user.main.infrastructure.config.UserProperties;
import com.user.main.shared.constants.MessagingConstants;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessagingIntegrationUnitTest {

    @Test
    void consumerRoutesMalformedMessagesToDlqWithoutRequeue() {
        AuthLifecycleEventHandlerService handler = mock(AuthLifecycleEventHandlerService.class);
        when(handler.processEvent(any(), any(), eq(1), any(), any(), any()))
                .thenThrow(new IllegalArgumentException("Invalid JSON event payload"));

        AuthEventsRabbitConsumer consumer = new AuthEventsRabbitConsumer(handler);
        Message badMessage = MessageBuilder.withBody("{not-json".getBytes(StandardCharsets.UTF_8))
                .setMessageId("evt-1")
                .setCorrelationId("trace-1")
                .setHeader("eventType", MessagingConstants.EVENT_ACCOUNT_REGISTERED)
                .setHeader("eventVersion", 1)
                .build();

        assertThrows(AmqpRejectAndDontRequeueException.class, () -> consumer.onAccountEvent(badMessage));

        Message validMessage = MessageBuilder.withBody("{\"userId\":\"11111111-1111-1111-1111-111111111111\"}".getBytes(StandardCharsets.UTF_8))
                .setMessageId("evt-2")
                .setHeader("eventType", MessagingConstants.EVENT_PERMISSIONS_INVALIDATED)
                .build();
        when(handler.processEvent(eq("evt-2"), eq(MessagingConstants.EVENT_PERMISSIONS_INVALIDATED), eq(1), any(), any(), any()))
                .thenReturn(true);

        consumer.onPermissionInvalidatedEvent(validMessage);
        verify(handler).processEvent(eq("evt-2"), eq(MessagingConstants.EVENT_PERMISSIONS_INVALIDATED), eq(1), any(), any(), any());
    }

    @SuppressWarnings("unchecked")
    @Test
    void outboxPublisherPublishesAndRetriesWithExponentialBackoff() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        ObjectProvider<RabbitTemplate> rabbitProvider = mock(ObjectProvider.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);

        UserProperties props = new UserProperties();
        props.getMessaging().setEnabled(true);
        props.getMessaging().setUserExchange("kaamio.user.events");

        Instant now = Instant.parse("2026-12-08T12:00:00Z");
        OutboxEventEntity okEvent = new OutboxEventEntity();
        okEvent.setId(UUID.randomUUID());
        okEvent.setEventType(MessagingConstants.EVENT_USER_PROFILE_CREATED);
        okEvent.setEventVersion(1);
        okEvent.setRoutingKey(MessagingConstants.ROUTING_USER_PROFILE_CREATED);
        okEvent.setCorrelationId("trace-1");
        okEvent.setPayload("{}");
        okEvent.setStatus(OutboxStatus.PENDING);

        OutboxEventEntity failingEvent = new OutboxEventEntity();
        failingEvent.setId(UUID.randomUUID());
        failingEvent.setEventType(MessagingConstants.EVENT_USER_PROFILE_UPDATED);
        failingEvent.setEventVersion(1);
        failingEvent.setRoutingKey(MessagingConstants.ROUTING_USER_PROFILE_UPDATED);
        failingEvent.setCorrelationId("trace-2");
        failingEvent.setPayload("{}");
        failingEvent.setStatus(OutboxStatus.PENDING);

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
        }).when(rabbitTemplate).send(eq("kaamio.user.events"), eq(MessagingConstants.ROUTING_USER_PROFILE_CREATED), any(Message.class));
        doThrow(new RuntimeException("RabbitMQ down"))
                .when(rabbitTemplate)
                .send(eq("kaamio.user.events"), eq(MessagingConstants.ROUTING_USER_PROFILE_UPDATED), any(Message.class));

        UserOutboxPublisher publisher = new UserOutboxPublisher(repo, rabbitProvider, props, txTemplate, Clock.fixed(now, ZoneOffset.UTC));
        publisher.publishPendingEvents();

        assertEquals(OutboxStatus.PUBLISHED, okEvent.getStatus());
        assertEquals(OutboxStatus.PENDING, failingEvent.getStatus());
        assertEquals(1, failingEvent.getRetryCount());
        assertTrue(failingEvent.getNextAttemptAt().isAfter(now));
    }
}
