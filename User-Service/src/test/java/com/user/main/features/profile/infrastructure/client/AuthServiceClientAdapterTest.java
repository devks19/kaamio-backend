package com.user.main.features.profile.infrastructure.client;

import com.user.main.features.profile.application.port.out.AuthAccountClientPort;
import com.user.main.infrastructure.config.UserProperties;
import com.user.main.infrastructure.security.AuthzSnapshotService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceClientAdapterTest {

    @Test
    void fetchesAuthoritiesAndTripsBackoffWhenAuthServiceFails() {
        AuthServiceFeignClient feignClient = mock(AuthServiceFeignClient.class);
        UserProperties props = new UserProperties();
        props.getAuthClient().setEnabled(true);
        props.getAuthClient().setFailureBackoff(Duration.ofSeconds(20));

        Instant[] now = new Instant[]{Instant.parse("2026-12-08T12:00:00Z")};
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override
            public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override
            public Instant instant() { return now[0]; }
        };

        AuthServiceClientAdapter adapter = new AuthServiceClientAdapter(feignClient, props, mutableClock);

        UUID userId = UUID.randomUUID();
        when(feignClient.evaluatePermissions(any())).thenReturn(
                new AuthServiceFeignClient.AuthApiEnvelope<>(
                        false,
                        "ok",
                        new AuthServiceFeignClient.PermissionEvaluationPayload(
                                userId, true, true, Set.of("ROLE_SUPPORT"), Set.of("user:profile:read")
                        )
                )
        );
        AuthzSnapshotService.AuthzSnapshot snapshot = adapter.fetchAuthorities(userId);
        assertTrue(snapshot.active());
        assertEquals(Set.of("user:profile:read"), snapshot.permissions());

        when(feignClient.getAccountStatus(userId)).thenThrow(new RuntimeException("Auth service timeout"));
        Optional<AuthAccountClientPort.AuthAccountStatusSnapshot> s1 = adapter.fetchAccountStatus(userId);
        assertTrue(s1.isEmpty());

        // Second call within backoff window returns fallback without invoking Feign
        assertNull(adapter.fetchAuthorities(userId));
        verify(feignClient, times(1)).evaluatePermissions(any());
        verify(feignClient, times(1)).getAccountStatus(userId);
    }
}
