package com.user.main.features.lifecycle.application.service;

import com.user.main.features.lifecycle.infrastructure.persistence.entity.UserEventInboxEntity;
import com.user.main.features.lifecycle.infrastructure.persistence.repository.JpaUserEventInboxRepository;
import com.user.main.features.profile.application.service.UserProfileService;
import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileStatus;
import com.user.main.features.profile.domain.enums.ProfileVisibility;
import com.user.main.features.profile.infrastructure.persistence.entity.UserProfileEntity;
import com.user.main.features.profile.infrastructure.persistence.repository.JpaUserProfileRepository;
import com.user.main.infrastructure.security.AuthzSnapshotService;
import com.user.main.shared.constants.MessagingConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Idempotent, out-of-order-safe processor for Auth Service lifecycle and permission invalidation events.
 */
@Slf4j
@Service
public class AuthLifecycleEventHandlerService {

    private final JpaUserEventInboxRepository inboxRepository;
    private final JpaUserProfileRepository profileRepository;
    private final UserProfileService profileService;
    private final UserOutboxService outboxService;
    private final AuthzSnapshotService authzSnapshotService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public AuthLifecycleEventHandlerService(
            JpaUserEventInboxRepository inboxRepository,
            JpaUserProfileRepository profileRepository,
            UserProfileService profileService,
            UserOutboxService outboxService,
            AuthzSnapshotService authzSnapshotService,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.inboxRepository = inboxRepository;
        this.profileRepository = profileRepository;
        this.profileService = profileService;
        this.outboxService = outboxService;
        this.authzSnapshotService = authzSnapshotService;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    public boolean processEvent(
            String eventId,
            String eventType,
            int eventVersion,
            String correlationId,
            Instant occurredAt,
            String payloadJson
    ) {
        JsonNode payload = parsePayload(payloadJson);
        String resolvedEventId = resolveEventId(eventId, eventType, payloadJson);
        UUID aggregateId = extractUuid(payload, "userId");
        if (aggregateId == null) {
            aggregateId = extractUuid(payload, "roleId");
        }
        final UUID finalAggregateId = aggregateId;
        final Instant eventTime = occurredAt != null ? occurredAt : clock.instant();

        try {
            return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
                if (inboxRepository.existsByEventId(resolvedEventId)) {
                    log.debug("Skipping duplicate auth event eventId={} type={}", resolvedEventId, eventType);
                    return false;
                }

                UserEventInboxEntity inbox = new UserEventInboxEntity();
                inbox.setId(UUID.randomUUID());
                inbox.setEventId(resolvedEventId);
                inbox.setEventType(eventType != null ? eventType : "UNKNOWN");
                inbox.setEventVersion(Math.max(1, eventVersion));
                inbox.setAggregateId(finalAggregateId);
                inbox.setCorrelationId(truncate(correlationId, 64));
                inbox.setPayload(payloadJson);
                inbox.setProcessedAt(clock.instant());
                inboxRepository.saveAndFlush(inbox);

                dispatchDomainUpdate(eventType, payload, eventTime);
                return true;
            }));
        } catch (DataIntegrityViolationException ex) {
            // Distinguish duplicate inbox eventId vs concurrent profile insertion race
            if (inboxRepository.existsByEventId(resolvedEventId)) {
                log.debug("Concurrent duplicate auth event ignored eventId={} type={}", resolvedEventId, eventType);
                return false;
            }
            // Retry once in a clean transaction if profile creation raced with POST /api/v1/users
            return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
                if (inboxRepository.existsByEventId(resolvedEventId)) {
                    return false;
                }
                UserEventInboxEntity inbox = new UserEventInboxEntity();
                inbox.setId(UUID.randomUUID());
                inbox.setEventId(resolvedEventId);
                inbox.setEventType(eventType != null ? eventType : "UNKNOWN");
                inbox.setEventVersion(Math.max(1, eventVersion));
                inbox.setAggregateId(finalAggregateId);
                inbox.setCorrelationId(truncate(correlationId, 64));
                inbox.setPayload(payloadJson);
                inbox.setProcessedAt(clock.instant());
                inboxRepository.saveAndFlush(inbox);

                dispatchDomainUpdate(eventType, payload, eventTime);
                return true;
            }));
        }
    }

    private void dispatchDomainUpdate(String eventType, JsonNode payload, Instant eventTime) {
        if (eventType == null) {
            throw new IllegalArgumentException("Missing eventType header/payload");
        }
        switch (eventType) {
            case MessagingConstants.EVENT_ACCOUNT_REGISTERED, MessagingConstants.EVENT_ACCOUNT_CREATED ->
                    handleAccountCreated(payload, eventTime);
            case MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED ->
                    handleAccountStatusChanged(payload, eventTime);
            case MessagingConstants.EVENT_ACCOUNT_ACTIVATED ->
                    applyStatusTransition(payload, null, AccountLifecycleState.ACTIVE, "ACCOUNT_ACTIVATED", eventTime);
            case MessagingConstants.EVENT_ACCOUNT_SUSPENDED ->
                    applyStatusTransition(payload, null, AccountLifecycleState.SUSPENDED, "ACCOUNT_SUSPENDED", eventTime);
            case MessagingConstants.EVENT_ACCOUNT_DEACTIVATED ->
                    applyStatusTransition(payload, null, AccountLifecycleState.DEACTIVATED, "ACCOUNT_DEACTIVATED", eventTime);
            case MessagingConstants.EVENT_ACCOUNT_DELETED ->
                    applyStatusTransition(payload, null, AccountLifecycleState.DELETED, "ACCOUNT_DELETED", eventTime);
            case MessagingConstants.EVENT_PERMISSIONS_INVALIDATED ->
                    handlePermissionsInvalidated(payload);
            default -> log.info("Ignoring unhandled auth event type={}", eventType);
        }
    }

    private void handleAccountCreated(JsonNode payload, Instant eventTime) {
        UUID userId = requireUserId(payload);
        String email = normalizeEmail(textOrNull(payload, "email"));
        AccountLifecycleState initialState = parseState(textOrNull(payload, "status"), AccountLifecycleState.PENDING_VERIFICATION);
        boolean emailVerified = payload.has("emailVerified") && payload.get("emailVerified").asBoolean(false);

        UserProfileEntity existing = profileRepository.findByAuthUserIdForUpdate(userId).orElse(null);
        Instant now = clock.instant();
        if (existing == null) {
            UserProfileEntity profile = new UserProfileEntity();
            profile.setId(UUID.randomUUID());
            profile.setAuthUserId(userId);
            profile.setPrimaryEmail(email);
            profile.setAccountStatus(initialState);
            profile.setEmailVerified(emailVerified);
            profile.setProfileStatus(
                    (initialState == AccountLifecycleState.DEACTIVATED || initialState == AccountLifecycleState.DELETED)
                            ? ProfileStatus.DEACTIVATED
                            : ProfileStatus.ACTIVE
            );
            profile.setProfileCompleted(false);
            profile.setCompletionPercentage(0);
            profile.setVisibility(ProfileVisibility.PUBLIC);
            profile.setLastAuthEventAt(eventTime);
            profile.setCreatedAt(now);
            profile.setUpdatedAt(now);

            profileRepository.saveAndFlush(profile);
            profileService.createDefaultContactAndPreferences(profile.getId(), now);
            outboxService.enqueue(
                    "UserProfile",
                    userId,
                    MessagingConstants.EVENT_USER_PROFILE_CREATED,
                    MessagingConstants.ROUTING_USER_PROFILE_CREATED,
                    Map.of("userId", userId, "profileStatus", profile.getProfileStatus().name())
            );
        } else {
            // Reconcile if skeleton was created earlier by an out-of-order status event or POST /users
            if ((existing.getPrimaryEmail() == null || existing.getPrimaryEmail().isBlank()) && email != null) {
                existing.setPrimaryEmail(email);
            }
            if (existing.getLastAuthEventAt() == null) {
                existing.setAccountStatus(initialState);
                if (emailVerified) {
                    existing.setEmailVerified(true);
                }
                existing.setLastAuthEventAt(eventTime);
            }
            existing.setUpdatedAt(now);
            profileRepository.saveAndFlush(existing);
        }
        profileService.evictProfileCache(userId);
    }

    private void handleAccountStatusChanged(JsonNode payload, Instant eventTime) {
        AccountLifecycleState previousState = parseState(textOrNull(payload, "previousStatus"), null);
        AccountLifecycleState newState = parseState(textOrNull(payload, "newStatus"), null);
        if (newState == null) {
            throw new IllegalArgumentException("AccountStatusChanged event missing valid newStatus");
        }
        String reason = textOrNull(payload, "reason");
        applyStatusTransition(payload, previousState, newState, reason, eventTime);
    }

    private void applyStatusTransition(
            JsonNode payload,
            AccountLifecycleState expectedPreviousState,
            AccountLifecycleState targetState,
            String reason,
            Instant eventTime
    ) {
        UUID userId = requireUserId(payload);
        Instant now = clock.instant();
        boolean verifiedByReason = "EMAIL_VERIFIED".equalsIgnoreCase(reason)
                || (payload.has("emailVerified") && payload.get("emailVerified").asBoolean(false));

        UserProfileEntity existing = profileRepository.findByAuthUserIdForUpdate(userId).orElse(null);
        if (existing == null) {
            // Out-of-order status event arrived before AccountRegistered: store reconciled skeleton
            UserProfileEntity skeleton = new UserProfileEntity();
            skeleton.setId(UUID.randomUUID());
            skeleton.setAuthUserId(userId);
            skeleton.setAccountStatus(targetState);
            skeleton.setEmailVerified(verifiedByReason);
            skeleton.setProfileStatus(
                    (targetState == AccountLifecycleState.DEACTIVATED || targetState == AccountLifecycleState.DELETED)
                            ? ProfileStatus.DEACTIVATED
                            : ProfileStatus.ACTIVE
            );
            skeleton.setProfileCompleted(false);
            skeleton.setCompletionPercentage(0);
            skeleton.setVisibility(ProfileVisibility.PUBLIC);
            skeleton.setLastAuthEventAt(eventTime);
            skeleton.setCreatedAt(now);
            skeleton.setUpdatedAt(now);
            profileRepository.saveAndFlush(skeleton);
            profileService.createDefaultContactAndPreferences(skeleton.getId(), now);
            profileService.evictProfileCache(userId);
            return;
        }

        if (isStaleOutOfOrderEvent(existing, expectedPreviousState, targetState, eventTime)) {
            log.info("Ignoring stale out-of-order auth event userId={} current={} expectedPrev={} target={} eventTime={}",
                    userId, existing.getAccountStatus(), expectedPreviousState, targetState, eventTime);
            return;
        }

        existing.setAccountStatus(targetState);
        if (verifiedByReason) {
            existing.setEmailVerified(true);
        }
        if (targetState == AccountLifecycleState.DEACTIVATED || targetState == AccountLifecycleState.DELETED) {
            existing.setProfileStatus(ProfileStatus.DEACTIVATED);
            outboxService.enqueue(
                    "UserProfile",
                    userId,
                    MessagingConstants.EVENT_USER_PROFILE_DEACTIVATED,
                    MessagingConstants.ROUTING_USER_PROFILE_DEACTIVATED,
                    Map.of("userId", userId, "reason", reason != null ? reason : targetState.name())
            );
        }
        if (existing.getLastAuthEventAt() == null || eventTime.isAfter(existing.getLastAuthEventAt())) {
            existing.setLastAuthEventAt(eventTime);
        }
        existing.setUpdatedAt(now);
        profileRepository.saveAndFlush(existing);
        profileService.evictProfileCache(userId);
        authzSnapshotService.evictUserAuthz(userId);
    }

    private boolean isStaleOutOfOrderEvent(
            UserProfileEntity existing,
            AccountLifecycleState expectedPreviousState,
            AccountLifecycleState targetState,
            Instant eventTime
    ) {
        if (existing.getAccountStatus() == AccountLifecycleState.DELETED
                && targetState != AccountLifecycleState.DELETED) {
            return true;
        }
        if (existing.getLastAuthEventAt() != null && eventTime.isBefore(existing.getLastAuthEventAt())) {
            return true;
        }
        if (expectedPreviousState != null
                && existing.getAccountStatus() != expectedPreviousState
                && expectedPreviousState == AccountLifecycleState.PENDING_VERIFICATION
                && targetState == AccountLifecycleState.ACTIVE
                && (existing.getAccountStatus() == AccountLifecycleState.SUSPENDED
                || existing.getAccountStatus() == AccountLifecycleState.DEACTIVATED)) {
            return true;
        }
        return false;
    }

    private void handlePermissionsInvalidated(JsonNode payload) {
        UUID userId = extractUuid(payload, "userId");
        if (userId != null) {
            authzSnapshotService.evictUserAuthz(userId);
        } else {
            authzSnapshotService.evictAllAuthzCache();
        }
    }

    private JsonNode parsePayload(String payloadJson) {
        try {
            return objectMapper.readTree(payloadJson);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid JSON event payload", ex);
        }
    }

    private UUID requireUserId(JsonNode payload) {
        UUID userId = extractUuid(payload, "userId");
        if (userId == null) {
            throw new IllegalArgumentException("Event payload missing userId");
        }
        return userId;
    }

    private UUID extractUuid(JsonNode payload, String field) {
        String raw = textOrNull(payload, field);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String textOrNull(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        String value = node.get(field).asString();
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private AccountLifecycleState parseState(String raw, AccountLifecycleState fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return AccountLifecycleState.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    private String resolveEventId(String eventId, String eventType, String payloadJson) {
        if (eventId != null && !eventId.isBlank()) {
            return eventId.trim();
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((eventType + ":" + payloadJson).getBytes(StandardCharsets.UTF_8));
            return "hash-" + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
