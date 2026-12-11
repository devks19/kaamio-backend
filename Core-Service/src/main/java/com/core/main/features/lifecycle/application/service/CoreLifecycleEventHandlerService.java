package com.core.main.features.lifecycle.application.service;

import com.core.main.features.assignment.infrastructure.persistence.repository.JpaProviderAvailabilityRepository;
import com.core.main.features.lifecycle.infrastructure.persistence.entity.CoreEventInboxEntity;
import com.core.main.features.lifecycle.infrastructure.persistence.repository.JpaCoreEventInboxRepository;
import com.core.main.infrastructure.security.AuthzSnapshotService;
import com.core.main.shared.constants.MessagingConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CoreLifecycleEventHandlerService {

    private final JpaCoreEventInboxRepository inboxRepository;
    private final JpaProviderAvailabilityRepository providerAvailabilityRepository;
    private final AuthzSnapshotService authzSnapshotService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * Processes upstream Auth, Employee, and Customer lifecycle events idempotently.
     */
    @Transactional
    public boolean processEvent(
            String eventId,
            String eventType,
            int eventVersion,
            String correlationId,
            Instant occurredAt,
            String rawPayload
    ) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("Event ID is missing");
        }
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("Event type is missing");
        }
        if (inboxRepository.existsByEventId(eventId)) {
            return false;
        }

        JsonNode payload = parsePayload(rawPayload);
        Instant effectiveTime = resolveOccurredAt(payload, occurredAt);
        UUID aggregateId = readUuidOptional(payload, "employeeId");
        if (aggregateId == null) {
            aggregateId = readUuidOptional(payload, "userId");
        }
        if (aggregateId == null) {
            aggregateId = readUuidOptional(payload, "customerId");
        }

        CoreEventInboxEntity inbox = new CoreEventInboxEntity();
        inbox.setId(UUID.randomUUID());
        inbox.setEventId(eventId);
        inbox.setEventType(eventType);
        inbox.setEventVersion(Math.max(eventVersion, 1));
        inbox.setAggregateId(aggregateId);
        inbox.setCorrelationId(correlationId);
        inbox.setPayload(rawPayload);
        inbox.setProcessedAt(clock.instant());

        try {
            inboxRepository.saveAndFlush(inbox);
        } catch (DataIntegrityViolationException ex) {
            return false;
        }

        switch (eventType) {
            case MessagingConstants.EVENT_PERMISSIONS_INVALIDATED -> {
                UUID userId = readUuidOptional(payload, "userId");
                if (userId != null) {
                    authzSnapshotService.evictUserAuthz(userId);
                } else {
                    authzSnapshotService.evictAllAuthzCache();
                }
            }
            case MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                 MessagingConstants.EVENT_ACCOUNT_SUSPENDED,
                 MessagingConstants.EVENT_ACCOUNT_DEACTIVATED,
                 MessagingConstants.EVENT_ACCOUNT_DELETED -> {
                UUID userId = readUuidOptional(payload, "userId");
                if (userId != null) {
                    authzSnapshotService.evictUserAuthz(userId);
                    String newStatus = readText(payload, "newStatus");
                    boolean active = !"SUSPENDED".equalsIgnoreCase(newStatus)
                            && !"DEACTIVATED".equalsIgnoreCase(newStatus)
                            && !"DELETED".equalsIgnoreCase(newStatus)
                            && !MessagingConstants.EVENT_ACCOUNT_DELETED.equals(eventType)
                            && !MessagingConstants.EVENT_ACCOUNT_SUSPENDED.equals(eventType)
                            && !MessagingConstants.EVENT_ACCOUNT_DEACTIVATED.equals(eventType);
                    syncProviderAccountState(userId, active, effectiveTime);
                }
            }
            case MessagingConstants.EVENT_EMPLOYEE_ACTIVATED -> {
                UUID employeeId = readUuidOptional(payload, "employeeId");
                if (employeeId != null) {
                    syncProviderAccountState(employeeId, true, effectiveTime);
                }
            }
            case MessagingConstants.EVENT_EMPLOYEE_UPDATED -> {
                UUID employeeId = readUuidOptional(payload, "employeeId");
                String employmentStatus = readText(payload, "employmentStatus");
                String accountStatus = readText(payload, "accountStatus");
                if (employeeId != null && (employmentStatus != null || accountStatus != null)) {
                    boolean employmentActive = employmentStatus == null || "ACTIVE".equalsIgnoreCase(employmentStatus);
                    boolean accountActive = accountStatus == null || "ACTIVE".equalsIgnoreCase(accountStatus);
                    if (accountStatus != null || !employmentActive) {
                        syncProviderAccountState(employeeId, employmentActive && accountActive, effectiveTime);
                    }
                }
            }
            case MessagingConstants.EVENT_EMPLOYEE_DEACTIVATED,
                 MessagingConstants.EVENT_EMPLOYEE_DELETED -> {
                UUID employeeId = readUuidOptional(payload, "employeeId");
                if (employeeId != null) {
                    syncProviderAccountState(employeeId, false, effectiveTime);
                }
            }
            default -> log.debug("Recorded upstream event {} ({})", eventType, eventId);
        }
        return true;
    }

    private void syncProviderAccountState(UUID providerId, boolean active, Instant occurredAt) {
        providerAvailabilityRepository.findByProviderIdForUpdate(providerId).ifPresent(provider -> {
            if (provider.getLastSyncedAt() != null && occurredAt.isBefore(provider.getLastSyncedAt())) {
                return;
            }
            provider.setAccountActive(active);
            if (!active) {
                provider.setAvailable(false);
            }
            provider.setLastSyncedAt(occurredAt);
            providerAvailabilityRepository.saveAndFlush(provider);
        });
    }

    private JsonNode parsePayload(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Event payload is empty");
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed JSON event payload", ex);
        }
    }

    private Instant resolveOccurredAt(JsonNode payload, Instant fallback) {
        String text = readText(payload, "occurredAt");
        if (text != null && !text.isBlank()) {
            try {
                return Instant.parse(text);
            } catch (Exception ignored) {
                // fallback
            }
        }
        return fallback != null ? fallback : clock.instant();
    }

    private UUID readUuidOptional(JsonNode node, String field) {
        String text = readText(node, field);
        if (text == null || text.isBlank()) return null;
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid UUID in field " + field, ex);
        }
    }

    private String readText(JsonNode node, String field) {
        JsonNode child = node.get(field);
        return (child == null || child.isNull()) ? null : child.asString();
    }
}
