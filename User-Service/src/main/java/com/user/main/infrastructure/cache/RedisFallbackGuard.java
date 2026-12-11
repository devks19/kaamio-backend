package com.user.main.infrastructure.cache;

import com.user.main.infrastructure.config.UserProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;

@Slf4j
@Component
public class RedisFallbackGuard {

    private final UserProperties userProperties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Clock clock;
    private volatile long suspendedUntilMillis;

    public RedisFallbackGuard(
            UserProperties userProperties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            Clock clock
    ) {
        this.userProperties = userProperties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.clock = clock;
    }

    public StringRedisTemplate activeRedisOrNull() {
        if (!userProperties.getCache().isRedisEnabled()) {
            return null;
        }
        if (clock.instant().toEpochMilli() < suspendedUntilMillis) {
            return null;
        }
        return redisTemplateProvider.getIfAvailable();
    }

    public void recordFailure(String operation, Exception ex) {
        long backoffMillis = userProperties.getCache().getRedisFailureBackoff().toMillis();
        long until = clock.instant().toEpochMilli() + backoffMillis;
        boolean newlyOpened = until > suspendedUntilMillis;
        suspendedUntilMillis = until;
        if (newlyOpened) {
            log.warn("Redis unavailable during {}; activating bounded local fallback for {} ms: {}",
                    operation, backoffMillis, ex.getMessage());
        }
    }
}
