package com.auth.main.infrastructure.security;

import com.auth.main.infrastructure.cache.TwoLevelCacheService;
import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.shared.constants.CacheConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TokenRevocationCacheService {

    private final TwoLevelCacheService cacheService;
    private final AuthProperties authProperties;
    private final Clock clock;

    public void blacklistAccessToken(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        Duration remaining = Duration.between(clock.instant(), expiresAt);
        if (remaining.isNegative() || remaining.isZero()) {
            return;
        }
        cacheService.setFlag(CacheConstants.TOKEN_BLACKLIST_PREFIX + "jti:" + jti, "1", remaining);
    }

    public boolean isAccessTokenBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return cacheService.hasFlag(CacheConstants.TOKEN_BLACKLIST_PREFIX + "jti:" + jti);
    }

    public void revokeAllAccessTokensForUser(UUID userId) {
        long revokedAtEpochMillis = clock.instant().toEpochMilli();
        Duration ttl = authProperties.getJwt().getAccessTokenTtl().plusMinutes(1);
        cacheService.put(
                CacheConstants.TOKEN_BLACKLIST_PREFIX + "user:" + userId,
                Long.valueOf(revokedAtEpochMillis),
                ttl,
                0
        );
    }

    public boolean isUserTokenRevoked(UUID userId, Instant tokenIssuedAt) {
        String key = CacheConstants.TOKEN_BLACKLIST_PREFIX + "user:" + userId;
        Long revokedAtMillis = cacheService.getIfPresent(key, Long.class);
        if (revokedAtMillis == null) {
            return false;
        }
        return !tokenIssuedAt.isAfter(Instant.ofEpochMilli(revokedAtMillis));
    }
}
