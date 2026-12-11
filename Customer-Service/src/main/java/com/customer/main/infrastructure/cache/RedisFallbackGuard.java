package com.customer.main.infrastructure.cache;

import com.customer.main.infrastructure.config.CustomerProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;

@Slf4j
@Component
public class RedisFallbackGuard {

    private final CustomerProperties customerProperties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Clock clock;
    private volatile long suspendedUntilMillis;

    public RedisFallbackGuard(
            CustomerProperties customerProperties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            Clock clock
    ) {
        this.customerProperties = customerProperties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.clock = clock;
    }

    public StringRedisTemplate activeRedisOrNull() {
        if (!customerProperties.getCache().isRedisEnabled()) {
            return null;
        }
        if (clock.instant().toEpochMilli() < suspendedUntilMillis) {
            return null;
        }
        return redisTemplateProvider.getIfAvailable();
    }

    public void recordFailure(String operation, Exception ex) {
        long backoffMillis = customerProperties.getCache().getRedisFailureBackoff().toMillis();
        long until = clock.instant().toEpochMilli() + backoffMillis;
        boolean newlyOpened = until > suspendedUntilMillis;
        suspendedUntilMillis = until;
        if (newlyOpened) {
            log.warn("Redis unavailable during {}; activating bounded local fallback for {} ms: {}",
                    operation, backoffMillis, ex.getMessage());
        }
    }
}
