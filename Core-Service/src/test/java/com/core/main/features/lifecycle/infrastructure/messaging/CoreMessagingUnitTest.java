package com.core.main.features.lifecycle.infrastructure.messaging;

import com.core.main.features.lifecycle.application.service.CoreLifecycleEventHandlerService;
import com.core.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.core.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import com.core.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.core.main.infrastructure.config.CoreProperties;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoreMessagingUnitTest {

    @Test
    void consumerRoutesMalformedMessagesToDlqAndDelegatesValidEvents() {
        CoreLifecycleEventHandlerService handler = mock(CoreLifecycleEventHandlerService.class);
        CoreEventsRabbitConsumer consumer = new CoreEventsRabbitConsumer(handler);

        MessageProperties props = new MessageProperties();
        props.setMessageId("core-evt-1");
        props.setCorrelationId("trace-core-1");
        props.setHeader("eventType", "EmployeeDeactivated");
        props.setHeader("eventVersion", 1);
        Message valid = new Message("{\"employeeId\":\"11111111-1111-1111-1111-111111111111\"}".getBytes(StandardCharsets.UTF_8), props);

        consumer.onEmployeeEvent(valid);
        verify(handler).processEvent(eq("core-evt-1"), eq("EmployeeDeactivated"), eq(1), eq("trace-core-1"), any(), any());

        doThrow(new IllegalArgumentException("bad payload")).when(handler).processEvent(any(), any(), eq(1), any(), any(), any());
        assertThatThrownBy(() -> consumer.onEmployeeEvent(valid))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @SuppressWarnings("unchecked")
    @Test
    void outboxPublisherDispatchesOutsideDbTransactionAndAppliesRetries() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        ObjectProvider<RabbitTemplate> rabbitProvider = mock(ObjectProvider.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);

        CoreProperties props = new CoreProperties();
        props.getMessaging().setEnabled(true);
        props.getMessaging().setCoreExchange("kaamio.core.events");

        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);

        TransactionTemplate txTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(new SimpleTransactionStatus());
            }

            @Override
            public void executeWithoutResult(java.util.function.Consumer<TransactionStatus> action) {
                action.accept(new SimpleTransactionStatus());
            }
        };

        OutboxEventEntity event = new OutboxEventEntity();
        event.setId(UUID.randomUUID());
        event.setAggregateType("ORDER");
        event.setAggregateId(UUID.randomUUID());
        event.setEventType("OrderAssigned");
        event.setEventVersion(1);
        event.setRoutingKey("core.order.assigned");
        event.setPayload("{\"orderId\":\"123\"}");
        event.setStatus(OutboxStatus.PENDING);
        event.setRetryCount(4);

        when(repo.findBatchForDispatch(eq(OutboxStatus.PENDING), eq(now), any())).thenReturn(List.of(event));
        when(repo.findById(event.getId())).thenReturn(Optional.of(event));

        CoreOutboxPublisher publisher = new CoreOutboxPublisher(repo, rabbitProvider, props, txTemplate, clock);

        doThrow(new RuntimeException("broker down")).when(rabbitTemplate)
                .send(any(String.class), any(String.class), any(Message.class));
        publisher.publishPendingEvents();

        assertThat(event.getRetryCount()).isEqualTo(5);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);

        event.setStatus(OutboxStatus.PENDING);
        event.setRetryCount(0);
        doAnswer(inv -> null).when(rabbitTemplate)
                .send(any(String.class), any(String.class), any(Message.class));
        publisher.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isEqualTo(now);
    }
}
