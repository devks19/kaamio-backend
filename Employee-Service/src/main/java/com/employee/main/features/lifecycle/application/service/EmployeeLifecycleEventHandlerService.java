package com.employee.main.features.lifecycle.application.service;

import com.employee.main.features.employee.application.port.out.EmployeeOutboxPort;
import com.employee.main.features.employee.domain.enums.AccountLifecycleState;
import com.employee.main.features.employee.domain.enums.EmployeeHistoryAction;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmployeeEntity;
import com.employee.main.features.employee.infrastructure.persistence.entity.EmploymentHistoryEntity;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmployeeRepository;
import com.employee.main.features.employee.infrastructure.persistence.repository.JpaEmploymentHistoryRepository;
import com.employee.main.features.lifecycle.infrastructure.persistence.entity.EmployeeEventInboxEntity;
import com.employee.main.features.lifecycle.infrastructure.persistence.repository.JpaEmployeeEventInboxRepository;
import com.employee.main.infrastructure.cache.TwoLevelCacheService;
import com.employee.main.infrastructure.security.AuthzSnapshotService;
import com.employee.main.shared.constants.CacheConstants;
import com.employee.main.shared.constants.MessagingConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmployeeLifecycleEventHandlerService {

    private final JpaEmployeeEventInboxRepository inboxRepository;
    private final JpaEmployeeRepository employeeRepository;
    private final JpaEmploymentHistoryRepository historyRepository;
    private final EmployeeOutboxPort outboxPort;
    private final AuthzSnapshotService authzSnapshotService;
    private final TwoLevelCacheService cacheService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * Processes Auth & User Service lifecycle events idempotently with out-of-order protection.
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

        EmployeeEventInboxEntity inbox = new EmployeeEventInboxEntity();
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

        dispatchEvent(eventType, correlationId, effectiveOccurredAt, payload);
        return true;
    }

    private void dispatchEvent(
            String eventType,
            String correlationId,
            Instant occurredAt,
            JsonNode payload
    ) {
        switch (eventType) {
            case MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED -> handleAccountStatusChange(
                    requireUuid(payload, "userId"),
                    parseLifecycleState(readText(payload, "newStatus")),
                    readText(payload, "reason"),
                    correlationId,
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_ACTIVATED -> handleAccountStatusChange(
                    requireUuid(payload, "userId"),
                    AccountLifecycleState.ACTIVE,
                    readText(payload, "reason"),
                    correlationId,
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_SUSPENDED -> handleAccountStatusChange(
                    requireUuid(payload, "userId"),
                    AccountLifecycleState.SUSPENDED,
                    readText(payload, "reason"),
                    correlationId,
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_DEACTIVATED -> handleAccountStatusChange(
                    requireUuid(payload, "userId"),
                    AccountLifecycleState.DEACTIVATED,
                    readText(payload, "reason"),
                    correlationId,
                    occurredAt
            );
            case MessagingConstants.EVENT_ACCOUNT_DELETED -> handleAccountDeleted(
                    requireUuid(payload, "userId"),
                    correlationId,
                    occurredAt
            );
            case MessagingConstants.EVENT_PERMISSIONS_INVALIDATED -> handlePermissionsInvalidated(payload);
            case MessagingConstants.EVENT_USER_PROFILE_UPDATED -> handleUserProfileUpdated(payload);
            case MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED -> handleUserProfileDeactivated(payload);
            default -> log.info("Recorded unhandled upstream event type={}", eventType);
        }
    }

    private void handleAccountStatusChange(
            UUID authUserId,
            AccountLifecycleState targetState,
            String reason,
            String correlationId,
            Instant occurredAt
    ) {
        authzSnapshotService.evictUserAuthz(authUserId);

        Optional<EmployeeEntity> optionalEmployee = employeeRepository.findByAuthUserId(authUserId);
        if (optionalEmployee.isEmpty()) {
            return;
        }

        EmployeeEntity employee = optionalEmployee.get();
        if (isStaleEvent(employee.getLastAuthEventAt(), occurredAt)) {
            log.info("Ignoring out-of-order account status event for employeeId={} authUserId={}",
                    employee.getId(), authUserId);
            return;
        }

        AccountLifecycleState previousState = employee.getAccountStatus();
        employee.setAccountStatus(targetState);
        employee.setLastAuthEventAt(occurredAt);
        employeeRepository.saveAndFlush(employee);

        if (previousState != targetState) {
            recordSyncHistory(employee.getId(), previousState.name(), targetState.name(), reason, occurredAt);
            outboxPort.enqueueEvent(
                    employee.getId(),
                    MessagingConstants.EVENT_EMPLOYEE_UPDATED,
                    MessagingConstants.ROUTING_EMPLOYEE_UPDATED,
                    correlationId,
                    Map.of(
                            "employeeId", employee.getId(),
                            "authUserId", authUserId,
                            "employeeCode", employee.getEmployeeCode(),
                            "workEmail", employee.getWorkEmail(),
                            "fullName", employee.getFullName(),
                            "employmentStatus", employee.getEmploymentStatus().name(),
                            "accountStatus", employee.getAccountStatus().name(),
                            "occurredAt", clock.instant().toString()
                    )
            );
        }
        cacheService.evict(CacheConstants.SUMMARY_PREFIX + employee.getId());
    }

    private void handleAccountDeleted(UUID authUserId, String correlationId, Instant occurredAt) {
        authzSnapshotService.evictUserAuthz(authUserId);

        Optional<EmployeeEntity> optionalEmployee = employeeRepository.findByAuthUserId(authUserId);
        if (optionalEmployee.isEmpty()) {
            return;
        }

        EmployeeEntity employee = optionalEmployee.get();
        if (isStaleEvent(employee.getLastAuthEventAt(), occurredAt)) {
            log.info("Ignoring out-of-order account deletion event for employeeId={}", employee.getId());
            return;
        }

        AccountLifecycleState previousState = employee.getAccountStatus();
        employee.setAccountStatus(AccountLifecycleState.DELETED);
        employee.setLastAuthEventAt(occurredAt);
        employeeRepository.saveAndFlush(employee);

        if (previousState != AccountLifecycleState.DELETED) {
            recordSyncHistory(employee.getId(), previousState.name(), AccountLifecycleState.DELETED.name(),
                    "Auth account deleted", occurredAt);
            outboxPort.enqueueEvent(
                    employee.getId(),
                    MessagingConstants.EVENT_EMPLOYEE_DELETED,
                    MessagingConstants.ROUTING_EMPLOYEE_DELETED,
                    correlationId,
                    Map.of(
                            "employeeId", employee.getId(),
                            "authUserId", authUserId,
                            "employeeCode", employee.getEmployeeCode(),
                            "occurredAt", clock.instant().toString()
                    )
            );
        }
        cacheService.evict(CacheConstants.SUMMARY_PREFIX + employee.getId());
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
        Optional<EmployeeEntity> optionalEmployee = employeeRepository.findByAuthUserId(userId);
        if (optionalEmployee.isEmpty()) {
            return;
        }
        EmployeeEntity employee = optionalEmployee.get();
        if (employee.getUserProfileId() == null) {
            employee.setUserProfileId(userId);
            employeeRepository.saveAndFlush(employee);
        }
        cacheService.evict(CacheConstants.SUMMARY_PREFIX + employee.getId());
    }

    private void handleUserProfileDeactivated(JsonNode payload) {
        UUID userId = requireUuid(payload, "userId");
        authzSnapshotService.evictUserAuthz(userId);
        employeeRepository.findByAuthUserId(userId)
                .ifPresent(emp -> cacheService.evict(CacheConstants.SUMMARY_PREFIX + emp.getId()));
    }

    private boolean isStaleEvent(Instant lastProcessed, Instant incomingOccurredAt) {
        return lastProcessed != null && incomingOccurredAt.isBefore(lastProcessed);
    }

    private void recordSyncHistory(
            UUID employeeId,
            String previousState,
            String newState,
            String reason,
            Instant occurredAt
    ) {
        EmploymentHistoryEntity history = new EmploymentHistoryEntity();
        history.setId(UUID.randomUUID());
        history.setEmployeeId(employeeId);
        history.setAction(EmployeeHistoryAction.ACCOUNT_STATE_SYNCED);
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
