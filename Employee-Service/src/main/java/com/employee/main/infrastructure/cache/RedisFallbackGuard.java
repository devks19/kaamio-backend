package com.employee.main.infrastructure.cache;

import com.employee.main.infrastructure.config.EmployeeProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;

@Slf4j
@Component
public class RedisFallbackGuard {

    private final EmployeeProperties employeeProperties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Clock clock;
    private volatile long suspendedUntilMillis;

    public RedisFallbackGuard(
            EmployeeProperties employeeProperties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            Clock clock
    ) {
        this.employeeProperties = employeeProperties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.clock = clock;
    }

    public StringRedisTemplate activeRedisOrNull() {
        if (!employeeProperties.getCache().isRedisEnabled()) {
            return null;
        }
        if (clock.instant().toEpochMilli() < suspendedUntilMillis) {
            return null;
        }
        return redisTemplateProvider.getIfAvailable();
    }

    public void recordFailure(String operation, Exception ex) {
        long backoffMillis = employeeProperties.getCache().getRedisFailureBackoff().toMillis();
        long until = clock.instant().toEpochMilli() + backoffMillis;
        boolean newlyOpened = until > suspendedUntilMillis;
        suspendedUntilMillis = until;
        if (newlyOpened) {
            log.warn("Redis unavailable during {}; activating bounded local fallback for {} ms: {}",
                    operation, backoffMillis, ex.getMessage());
        }
    }
}
