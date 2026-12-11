package com.user.main.features.lifecycle;

import com.user.main.features.contact.infrastructure.persistence.repository.JpaUserContactRepository;
import com.user.main.features.contact.infrastructure.persistence.repository.JpaUserPreferenceRepository;
import com.user.main.features.lifecycle.application.service.AuthLifecycleEventHandlerService;
import com.user.main.features.lifecycle.infrastructure.persistence.repository.JpaUserEventInboxRepository;
import com.user.main.features.lifecycle.infrastructure.persistence.repository.OutboxEventRepository;
import com.user.main.features.profile.domain.enums.AccountLifecycleState;
import com.user.main.features.profile.domain.enums.ProfileStatus;
import com.user.main.features.profile.infrastructure.persistence.entity.UserProfileEntity;
import com.user.main.features.profile.infrastructure.persistence.repository.JpaUserProfileRepository;
import com.user.main.infrastructure.cache.TwoLevelCacheService;
import com.user.main.shared.constants.CacheConstants;
import com.user.main.shared.constants.MessagingConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class AuthLifecycleEventIntegrationTest {

    @Autowired
    private AuthLifecycleEventHandlerService handlerService;
    @Autowired
    private JpaUserProfileRepository profileRepository;
    @Autowired
    private JpaUserContactRepository contactRepository;
    @Autowired
    private JpaUserPreferenceRepository preferenceRepository;
    @Autowired
    private JpaUserEventInboxRepository inboxRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private TwoLevelCacheService cacheService;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void accountRegisteredIsIdempotentAndCreatesProfileContactPreferencesAndOutboxEvent() throws Exception {
        UUID userId = UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();
        String email = "evt-user-" + userId + "@kaamio.test";
        String payload = objectMapper.writeValueAsString(Map.of(
                "userId", userId,
                "email", email,
                "roles", Set.of("ROLE_CUSTOMER"),
                "status", "PENDING_VERIFICATION",
                "emailVerified", false
        ));

        Instant t0 = Instant.parse("2026-12-08T10:00:00Z");

        // Concurrent duplicate delivery of the same eventId processes exactly once
        int threads = 4;
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger processedCount = new AtomicInteger(0);
        AtomicInteger skippedCount = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            java.util.List<Future<?>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    boolean processed = handlerService.processEvent(
                            eventId,
                            MessagingConstants.EVENT_ACCOUNT_REGISTERED,
                            1,
                            "trace-dup",
                            t0,
                            payload
                    );
                    if (processed) {
                        processedCount.incrementAndGet();
                    } else {
                        skippedCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertEquals(1, processedCount.get());
        assertEquals(threads - 1, skippedCount.get());
        assertTrue(inboxRepository.existsByEventId(eventId));

        UserProfileEntity profile = profileRepository.findByAuthUserId(userId).orElseThrow();
        assertEquals(email, profile.getPrimaryEmail());
        assertEquals(AccountLifecycleState.PENDING_VERIFICATION, profile.getAccountStatus());
        assertFalse(profile.isEmailVerified());
        assertTrue(contactRepository.existsById(profile.getId()));
        assertTrue(preferenceRepository.existsById(profile.getId()));

        long createdOutboxCount = outboxEventRepository.findAll().stream()
                .filter(e -> userId.equals(e.getAggregateId())
                        && MessagingConstants.EVENT_USER_PROFILE_CREATED.equals(e.getEventType()))
                .count();
        assertEquals(1, createdOutboxCount);
    }

    @Test
    void outOfOrderEventsAreReconciledSafelyWithoutDowngradingNewerStates() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = "ooo-" + userId + "@kaamio.test";
        Instant t1 = Instant.parse("2026-12-08T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-08T10:01:00Z");
        Instant t3 = Instant.parse("2026-12-08T10:02:00Z");

        // 1. AccountStatusChanged (ACTIVE via EMAIL_VERIFIED) arrives BEFORE AccountRegistered
        handlerService.processEvent(
                UUID.randomUUID().toString(),
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-ooo-1",
                t2,
                objectMapper.writeValueAsString(Map.of(
                        "userId", userId,
                        "previousStatus", "PENDING_VERIFICATION",
                        "newStatus", "ACTIVE",
                        "reason", "EMAIL_VERIFIED"
                ))
        );

        UserProfileEntity skeleton = profileRepository.findByAuthUserId(userId).orElseThrow();
        assertEquals(AccountLifecycleState.ACTIVE, skeleton.getAccountStatus());
        assertTrue(skeleton.isEmailVerified());

        // 2. AccountRegistered arrives late -> enriches email WITHOUT reverting ACTIVE back to PENDING_VERIFICATION
        handlerService.processEvent(
                UUID.randomUUID().toString(),
                MessagingConstants.EVENT_ACCOUNT_REGISTERED,
                1,
                "trace-ooo-2",
                t1,
                objectMapper.writeValueAsString(Map.of(
                        "userId", userId,
                        "email", email,
                        "status", "PENDING_VERIFICATION",
                        "emailVerified", false
                ))
        );

        UserProfileEntity enriched = profileRepository.findByAuthUserId(userId).orElseThrow();
        assertEquals(email, enriched.getPrimaryEmail());
        assertEquals(AccountLifecycleState.ACTIVE, enriched.getAccountStatus());
        assertTrue(enriched.isEmailVerified());

        // 3. AccountSuspended at t3 arrives, followed by stale AccountActivated at t2 -> stays SUSPENDED
        handlerService.processEvent(
                UUID.randomUUID().toString(),
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-ooo-3",
                t3,
                objectMapper.writeValueAsString(Map.of(
                        "userId", userId,
                        "previousStatus", "ACTIVE",
                        "newStatus", "SUSPENDED",
                        "reason", "SUSPENDED_BY_ADMIN"
                ))
        );

        handlerService.processEvent(
                UUID.randomUUID().toString(),
                MessagingConstants.EVENT_ACCOUNT_STATUS_CHANGED,
                1,
                "trace-ooo-4",
                t2,
                objectMapper.writeValueAsString(Map.of(
                        "userId", userId,
                        "previousStatus", "PENDING_VERIFICATION",
                        "newStatus", "ACTIVE",
                        "reason", "EMAIL_VERIFIED"
                ))
        );

        UserProfileEntity suspended = profileRepository.findByAuthUserId(userId).orElseThrow();
        assertEquals(AccountLifecycleState.SUSPENDED, suspended.getAccountStatus());

        // 4. AccountDeactivated deactivates profile and emits UserProfileDeactivated
        handlerService.processEvent(
                UUID.randomUUID().toString(),
                MessagingConstants.EVENT_ACCOUNT_DEACTIVATED,
                1,
                "trace-ooo-5",
                t3.plusSeconds(30),
                objectMapper.writeValueAsString(Map.of("userId", userId))
        );

        UserProfileEntity deactivated = profileRepository.findByAuthUserId(userId).orElseThrow();
        assertEquals(AccountLifecycleState.DEACTIVATED, deactivated.getAccountStatus());
        assertEquals(ProfileStatus.DEACTIVATED, deactivated.getProfileStatus());

        // 5. UserPermissionsInvalidated evicts cached authz snapshot
        cacheService.put(CacheConstants.AUTHZ_PREFIX + userId, "cached-authz", Duration.ofMinutes(5), 0);
        handlerService.processEvent(
                UUID.randomUUID().toString(),
                MessagingConstants.EVENT_PERMISSIONS_INVALIDATED,
                1,
                "trace-perm",
                t3.plusSeconds(60),
                objectMapper.writeValueAsString(Map.of("userId", userId))
        );
        assertNull(cacheService.getIfPresent(CacheConstants.AUTHZ_PREFIX + userId, String.class));
    }
}
