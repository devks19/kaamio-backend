package com.auth.main.infrastructure.cache;

import com.auth.main.infrastructure.config.AuthProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Lightweight circuit-breaker guard for Redis access so transient Redis outages
 * fail open to bounded local Caffeine fallback without stalling request threads.
 */
@Slf4j
@Component
public class RedisFallbackGuard {

    private final AuthProperties authProperties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Clock clock;
    private volatile long suspendedUntilMillis;

    public RedisFallbackGuard(
            AuthProperties authProperties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            Clock clock
    ) {
        this.authProperties = authProperties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.clock = clock;
    }

    public StringRedisTemplate activeRedisOrNull() {
        if (!authProperties.getCache().isRedisEnabled()) {
            return null;
        }
        if (clock.instant().toEpochMilli() < suspendedUntilMillis) {
            return null;
        }
        return redisTemplateProvider.getIfAvailable();
    }

    public void recordFailure(String operation, Exception ex) {
        long backoffMillis = authProperties.getCache().getRedisFailureBackoff().toMillis();
        long until = clock.instant().toEpochMilli() + backoffMillis;
        boolean newlyOpened = until > suspendedUntilMillis;
        suspendedUntilMillis = until;
        if (newlyOpened) {
            log.warn("Redis unavailable during {}; activating bounded local fallback for {} ms: {}",
                    operation, backoffMillis, ex.getMessage());
        }
    }
}
