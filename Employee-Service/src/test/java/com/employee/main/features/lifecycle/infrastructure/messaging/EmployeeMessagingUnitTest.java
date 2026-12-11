package com.employee.main.features.lifecycle.infrastructure.messaging;

import com.employee.main.features.lifecycle.application.service.EmployeeLifecycleEventHandlerService;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import com.employee.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.employee.main.infrastructure.config.EmployeeProperties;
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

class EmployeeMessagingUnitTest {

    @Test
    void consumerRoutesMalformedMessagesToDlqAndDelegatesValidEvents() {
        EmployeeLifecycleEventHandlerService handler = mock(EmployeeLifecycleEventHandlerService.class);
        EmployeeEventsRabbitConsumer consumer = new EmployeeEventsRabbitConsumer(handler);

        MessageProperties props = new MessageProperties();
        props.setMessageId("evt-1");
        props.setCorrelationId("trace-1");
        props.setHeader("eventType", "AccountStatusChanged");
        props.setHeader("eventVersion", 1);
        Message valid = new Message("{\"userId\":\"11111111-1111-1111-1111-111111111111\",\"newStatus\":\"SUSPENDED\"}".getBytes(StandardCharsets.UTF_8), props);

        consumer.onAuthAccountEvent(valid);
        verify(handler).processEvent(eq("evt-1"), eq("AccountStatusChanged"), eq(1), eq("trace-1"), any(), any());

        doThrow(new IllegalArgumentException("bad payload")).when(handler).processEvent(any(), any(), eq(1), any(), any(), any());
        assertThatThrownBy(() -> consumer.onAuthAccountEvent(valid))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @SuppressWarnings("unchecked")
    @Test
    void outboxPublisherDispatchesOutsideDbTransactionAndAppliesRetryBackoff() {
        OutboxEventRepository repo = mock(OutboxEventRepository.class);
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        ObjectProvider<RabbitTemplate> rabbitProvider = mock(ObjectProvider.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(rabbitTemplate);

        EmployeeProperties props = new EmployeeProperties();
        props.getMessaging().setEnabled(true);
        props.getMessaging().setEmployeeExchange("kaamio.employee.events");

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
        event.setAggregateType("EMPLOYEE");
        event.setAggregateId(UUID.randomUUID());
        event.setEventType("EmployeeCreated");
        event.setEventVersion(1);
        event.setRoutingKey("employee.created");
        event.setPayload("{\"employeeId\":\"test\"}");
        event.setStatus(OutboxStatus.PENDING);
        event.setRetryCount(4);

        when(repo.findBatchForDispatch(eq(OutboxStatus.PENDING), eq(now), any())).thenReturn(List.of(event));
        when(repo.findById(event.getId())).thenReturn(Optional.of(event));

        EmployeeOutboxPublisher publisher = new EmployeeOutboxPublisher(repo, rabbitProvider, props, txTemplate, clock);

        doThrow(new RuntimeException("broker offline")).when(rabbitTemplate)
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
