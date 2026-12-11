package com.auth.main.infrastructure.security;

import com.auth.main.infrastructure.cache.TwoLevelCacheService;
import com.auth.main.infrastructure.config.AuthProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TokenRevocationCacheServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void blacklistsJtiAndSupportsSubSecondUserLevelRevocation() {
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);
        TwoLevelCacheService cacheService = new TwoLevelCacheService(new AuthProperties(), redisProvider, new ObjectMapper());

        Instant t0 = Instant.parse("2026-12-08T12:00:00.100Z");
        Instant[] current = new Instant[]{t0};
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override
            public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override
            public Instant instant() { return current[0]; }
        };

        TokenRevocationCacheService service = new TokenRevocationCacheService(cacheService, new AuthProperties(), mutableClock);

        String jti = UUID.randomUUID().toString();
        assertFalse(service.isAccessTokenBlacklisted(jti));
        service.blacklistAccessToken(jti, t0.plusSeconds(300));
        assertTrue(service.isAccessTokenBlacklisted(jti));

        UUID userId = UUID.randomUUID();
        Instant tokenBeforeRevoke = t0;
        current[0] = t0.plusMillis(200);
        service.revokeAllAccessTokensForUser(userId);

        assertTrue(service.isUserTokenRevoked(userId, tokenBeforeRevoke));
        assertTrue(service.isUserTokenRevoked(userId, current[0]));

        // Token issued 10ms later within the SAME wall-clock second must NOT be treated as revoked
        Instant tokenAfterRevokeSameSecond = current[0].plusMillis(10);
        assertFalse(service.isUserTokenRevoked(userId, tokenAfterRevokeSameSecond));
    }
}
