package com.customer.main.features.lifecycle.application.service;

import com.customer.main.features.customer.domain.enums.AccountLifecycleState;
import com.customer.main.features.customer.domain.enums.CustomerHistoryAction;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerEntity;
import com.customer.main.features.customer.infrastructure.persistence.entity.CustomerStatusHistoryEntity;
import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerRepository;
import com.customer.main.features.customer.infrastructure.persistence.repository.JpaCustomerStatusHistoryRepository;
import com.customer.main.features.lifecycle.infrastructure.persistence.entity.CustomerEventInboxEntity;
import com.customer.main.features.lifecycle.infrastructure.persistence.repository.JpaCustomerEventInboxRepository;
import com.customer.main.infrastructure.cache.TwoLevelCacheService;
import com.customer.main.infrastructure.security.AuthzSnapshotService;
import com.customer.main.shared.constants.CacheConstants;
import com.customer.main.shared.constants.MessagingConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerLifecycleEventHandlerService {

    private final JpaCustomerEventInboxRepository inboxRepository;
    private final JpaCustomerRepository customerRepository;
    private final JpaCustomerStatusHistoryRepository historyRepository;
    private final AuthzSnapshotService authzSnapshotService;
    private final TwoLevelCacheService cacheService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * Processes Auth & User Service lifecycle events idempotently with out-of-order protection.
     * Supports multiple customer records linked to a single Auth account.
     *
     * @return true if newly processed, false if duplicate already recorded in inbox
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
            log.debug("Ignoring duplicate eventId={} type={}", eventId, eventType);
            return false;
        }

        JsonNode payload = parsePayload(rawPayload);
        Instant effectiveOccurredAt = resolveOccurredAt(payload, occurredAt);
        UUID aggregateId = readUuidOptional(payload, "userId");

        CustomerEventInboxEntity inbox = new CustomerEventInboxEntity();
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
            log.debug("Concurrent duplicate delivery detected for eventId={}", eventId);
            return false;
        }

        dispatchEvent(eventType, effectiveOccurredAt, payload);
        return true;
    }

    private void dispatchEvent(String eventType, Instant occurredAt, JsonNode payload) {
        switch (eventType) {
            case MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED -> handleAccountStateSync(
                    requireUuid(payload, "userId"),
                    parseLifecycleState(readText(payload, "newStatus")),
                    readText(payload, "reason"),
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_ACTIVATED -> handleAccountStateSync(
                    requireUuid(payload, "userId"),
                    AccountLifecycleState.ACTIVE,
                    readText(payload, "reason"),
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_SUSPENDED -> handleAccountStateSync(
                    requireUuid(payload, "userId"),
                    AccountLifecycleState.SUSPENDED,
                    readText(payload, "reason"),
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_DEACTIVATED -> handleAccountStateSync(
                    requireUuid(payload, "userId"),
                    AccountLifecycleState.DEACTIVATED,
                    readText(payload, "reason"),
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_DELETED -> handleAccountStateSync(
                    requireUuid(payload, "userId"),
                    AccountLifecycleState.DELETED,
                    "Auth account deleted",
                    occurredAt
            );
            case MessagingConstants.EVENT_PERMISSIONS_INVALIDATED -> handlePermissionsInvalidated(payload);
            case MessagingConstants.EVENT_USER_PROFILE_UPDATED -> handleUserProfileUpdated(payload);
            case MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED -> handleUserProfileDeactivated(payload);
            default -> log.info("Recorded unhandled upstream event type={}", eventType);
        }
    }

    private void handleAccountStateSync(
            UUID authUserId,
            AccountLifecycleState targetState,
            String reason,
            Instant occurredAt
    ) {
        authzSnapshotService.evictUserAuthz(authUserId);
        List<CustomerEntity> customers = customerRepository.findByAuthUserIdOrderByPrimaryForAccountDescCreatedAtAsc(authUserId);
        for (CustomerEntity customer : customers) {
            if (isStaleEvent(customer.getLastAuthEventAt(), occurredAt)) {
                log.info("Ignoring out-of-order account status event for customerId={} authUserId={}",
                        customer.getId(), authUserId);
                continue;
            }
            AccountLifecycleState previousState = customer.getAccountStatus();
            customer.setAccountStatus(targetState);
            customer.setLastAuthEventAt(occurredAt);
            customerRepository.saveAndFlush(customer);

            if (previousState != targetState) {
                recordSyncHistory(customer.getId(), previousState.name(), targetState.name(), reason, occurredAt);
            }
            cacheService.evict(CacheConstants.SUMMARY_PREFIX + customer.getId());
        }
    }

    private void handlePermissionsInvalidated(JsonNode payload) {
        UUID userId = readUuidOptional(payload, "userId");
        if (userId != null) {
            authzSnapshotService.evictUserAuthz(userId);
        } else {
            authzSnapshotService.evictAllAuthzCache();
        }
    }

    private void handleUserProfileUpdated(JsonNode payload) {
        UUID userId = requireUuid(payload, "userId");
        List<CustomerEntity> customers = customerRepository.findByAuthUserIdOrderByPrimaryForAccountDescCreatedAtAsc(userId);
        for (CustomerEntity customer : customers) {
            if (customer.getUserProfileId() == null) {
                customer.setUserProfileId(userId);
                customerRepository.saveAndFlush(customer);
            }
            cacheService.evict(CacheConstants.SUMMARY_PREFIX + customer.getId());
        }
    }

    private void handleUserProfileDeactivated(JsonNode payload) {
        UUID userId = requireUuid(payload, "userId");
        authzSnapshotService.evictUserAuthz(userId);
        List<CustomerEntity> customers = customerRepository.findByAuthUserIdOrderByPrimaryForAccountDescCreatedAtAsc(userId);
        for (CustomerEntity customer : customers) {
            cacheService.evict(CacheConstants.SUMMARY_PREFIX + customer.getId());
        }
    }

    private boolean isStaleEvent(Instant lastProcessed, Instant incomingOccurredAt) {
        return lastProcessed != null && incomingOccurredAt.isBefore(lastProcessed);
    }

    private void recordSyncHistory(
            UUID customerId,
            String previousState,
            String newState,
            String reason,
            Instant occurredAt
    ) {
        CustomerStatusHistoryEntity history = new CustomerStatusHistoryEntity();
        history.setId(UUID.randomUUID());
        history.setCustomerId(customerId);
        history.setAction(CustomerHistoryAction.ACCOUNT_STATE_SYNCED);
        history.setPreviousValue(previousState);
        history.setNewValue(newState);
        history.setReason(reason != null ? reason : "Synced from Auth lifecycle event");
        history.setChangedAt(occurredAt);
        historyRepository.save(history);
    }

    private JsonNode parsePayload(String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) {
            throw new IllegalArgumentException("Event payload is empty");
        }
        try {
            return objectMapper.readTree(rawPayload);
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
                // Fall back to header timestamp or system clock
            }
        }
        return fallback != null ? fallback : clock.instant();
    }

    private AccountLifecycleState parseLifecycleState(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            throw new IllegalArgumentException("Missing account status in event payload");
        }
        try {
            return AccountLifecycleState.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported account status: " + rawStatus);
        }
    }

    private UUID requireUuid(JsonNode payload, String field) {
        UUID value = readUuidOptional(payload, field);
        if (value == null) {
            throw new IllegalArgumentException("Missing required UUID field: " + field);
        }
        return value;
    }

    private UUID readUuidOptional(JsonNode payload, String field) {
        String text = readText(payload, field);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid UUID in field: " + field, ex);
        }
    }

    private String readText(JsonNode payload, String field) {
        JsonNode node = payload.get(field);
        return (node == null || node.isNull()) ? null : node.asString();
    }
}
