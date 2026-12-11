package com.notification.main.infrastructure.security;

import com.notification.main.infrastructure.cache.RedisFallbackGuard;
import com.notification.main.shared.constants.CacheConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TokenRevocationCheckService {

    private final RedisFallbackGuard redisFallbackGuard;

    public boolean isAccessTokenBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        StringRedisTemplate template = redisFallbackGuard.getTemplateIfAvailable();
        if (template == null) {
            return false;
        }
        return Boolean.TRUE.equals(redisFallbackGuard.execute(
                () -> Boolean.TRUE.equals(template.hasKey(CacheConstants.AUTH_TOKEN_BLACKLIST_PREFIX + "jti:" + jti)),
                false
        ));
    }

    public boolean isUserTokenRevoked(UUID userId, Instant tokenIssuedAt) {
        if (userId == null) {
            return false;
        }
        StringRedisTemplate template = redisFallbackGuard.getTemplateIfAvailable();
        if (template == null) {
            return false;
        }
        String revokedBefore = redisFallbackGuard.execute(
                () -> template.opsForValue().get(CacheConstants.AUTH_TOKEN_BLACKLIST_PREFIX + "user:" + userId),
                null
        );
        if (revokedBefore == null || revokedBefore.isBlank()) {
            return false;
        }
        try {
            long revokedEpochMs = Long.parseLong(revokedBefore);
            long issuedEpochMs = tokenIssuedAt != null ? tokenIssuedAt.toEpochMilli() : 0L;
            return issuedEpochMs < revokedEpochMs;
        } catch (NumberFormatException ex) {
            return false;
        }
    }
}
