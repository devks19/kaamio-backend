package com.employee.main.features.lifecycle.application.service;

import com.employee.main.features.employee.application.port.out.EmployeeOutboxPort;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import com.employee.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EmployeeOutboxService implements EmployeeOutboxPort {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void enqueueEvent(UUID aggregateId, String eventType, String routingKey, String correlationId, Object payload) {
        OutboxEventEntity event = new OutboxEventEntity();
        event.setId(UUID.randomUUID());
        event.setAggregateType("EMPLOYEE");
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setEventVersion(1);
        event.setRoutingKey(routingKey);
        event.setCorrelationId(correlationId);
        event.setPayload(serializePayload(payload));
        event.setStatus(OutboxStatus.PENDING);
        Instant now = clock.instant();
        event.setNextAttemptAt(now);
        event.setCreatedAt(now);
        outboxEventRepository.save(event);
    }

    private String serializePayload(Object payload) {
        if (payload instanceof String text) {
            return text;
        }
        return objectMapper.writeValueAsString(payload);
    }
}
