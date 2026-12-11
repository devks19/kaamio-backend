package com.user.main.features.lifecycle.application.service;

import com.user.main.features.lifecycle.infrastructure.persistence.entity.OutboxEventEntity;
import com.user.main.features.lifecycle.infrastructure.persistence.entity.OutboxStatus;
import com.user.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.user.main.shared.constants.SecurityConstants;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserOutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String aggregateType, UUID aggregateId, String eventType, String routingKey, Object payload) {
        Instant now = clock.instant();
        OutboxEventEntity entity = new OutboxEventEntity();
        entity.setId(UUID.randomUUID());
        entity.setAggregateType(aggregateType);
        entity.setAggregateId(aggregateId);
        entity.setEventType(eventType);
        entity.setEventVersion(1);
        entity.setRoutingKey(routingKey);
        entity.setCorrelationId(resolveCorrelationId());
        entity.setPayload(objectMapper.writeValueAsString(payload));
        entity.setStatus(OutboxStatus.PENDING);
        entity.setRetryCount(0);
        entity.setNextAttemptAt(now);
        entity.setCreatedAt(now);
        outboxEventRepository.save(entity);
    }

    private String resolveCorrelationId() {
        String traceId = MDC.get(SecurityConstants.MDC_TRACE_ID);
        return (traceId != null && !traceId.isBlank()) ? traceId : UUID.randomUUID().toString();
    }
}
