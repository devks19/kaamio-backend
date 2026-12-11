package com.employee.main.infrastructure.security;

import com.employee.main.infrastructure.cache.TwoLevelCacheService;
import com.employee.main.shared.constants.CacheConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Checks distributed Auth Service token blacklist entries in Redis when available.
 */
@Service
@RequiredArgsConstructor
public class TokenRevocationCheckService {

    private final TwoLevelCacheService cacheService;

    public boolean isAccessTokenBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return cacheService.hasFlag(CacheConstants.AUTH_TOKEN_BLACKLIST_PREFIX + "jti:" + jti);
    }

    public boolean isUserTokenRevoked(UUID userId, Instant tokenIssuedAt) {
        String key = CacheConstants.AUTH_TOKEN_BLACKLIST_PREFIX + "user:" + userId;
        Long revokedAtMillis = cacheService.getIfPresent(key, Long.class);
        if (revokedAtMillis == null) {
            return false;
        }
        return !tokenIssuedAt.isAfter(Instant.ofEpochMilli(revokedAtMillis));
    }
}
