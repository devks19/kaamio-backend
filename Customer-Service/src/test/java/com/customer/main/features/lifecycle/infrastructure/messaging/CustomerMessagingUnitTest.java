package com.customer.main.features.lifecycle.infrastructure.messaging;

import com.customer.main.features.lifecycle.application.service.CustomerLifecycleEventHandlerService;
import com.customer.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.customer.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import com.customer.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.customer.main.infrastructure.config.CustomerProperties;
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

class CustomerMessagingUnitTest {

    @Test
    void consumerRoutesMalformedMessagesToDlqAndProcessesValidEvents() {
        CustomerLifecycleEventHandlerService handler = mock(CustomerLifecycleEventHandlerService.class);
        CustomerEventsRabbitConsumer consumer = new CustomerEventsRabbitConsumer(handler);

        MessageProperties props = new MessageProperties();
        props.setMessageId("cust-evt-1");
        props.setCorrelationId("trace-c1");
        props.setHeader("eventType", "AccountStatusChanged");
        props.setHeader("eventVersion", 1);
        Message valid = new Message("{\"userId\":\"11111111-1111-1111-1111-111111111111\",\"newStatus\":\"ACTIVE\"}".getBytes(StandardCharsets.UTF_8), props);

        consumer.onAuthAccountEvent(valid);
        verify(handler).processEvent(eq("cust-evt-1"), eq("AccountStatusChanged"), eq(1), eq("trace-c1"), any(), any());

        doThrow(new IllegalArgumentException("bad event")).when(handler).processEvent(any(), any(), eq(1), any(), any(), any());
        assertThatThrownBy(() -> consumer.onAuthAccountEvent(valid))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @SuppressWarnings("unchecked")
    @Test
    void outboxPublisherDispatchesOutsideDbTransactionAndTracksRetries() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        ObjectProvider<RabbitTemplate> rabbitProvider = mock(ObjectProvider.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);

        CustomerProperties props = new CustomerProperties();
        props.getMessaging().setEnabled(true);
        props.getMessaging().setCustomerExchange("kaamio.customer.events");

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
        event.setAggregateType("CUSTOMER");
        event.setAggregateId(UUID.randomUUID());
        event.setEventType("CustomerCreated");
        event.setEventVersion(1);
        event.setRoutingKey("customer.created");
        event.setPayload("{\"customerId\":\"test\"}");
        event.setStatus(OutboxStatus.PENDING);
        event.setRetryCount(4);

        when(repo.findBatchForDispatch(eq(OutboxStatus.PENDING), eq(now), any())).thenReturn(List.of(event));
        when(repo.findById(event.getId())).thenReturn(Optional.of(event));

        CustomerOutboxPublisher publisher = new CustomerOutboxPublisher(repo, rabbitProvider, props, txTemplate, clock);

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
