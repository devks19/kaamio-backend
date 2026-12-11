package com.notification.main.infrastructure.cache;

import com.notification.main.infrastructure.config.NotificationProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

@Slf4j
@Component
public class RedisFallbackGuard {

    private final NotificationProperties properties;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Clock clock;
    private final AtomicReference<Instant> openUntil = new AtomicReference<>(Instant.EPOCH);

    public RedisFallbackGuard(
            NotificationProperties properties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            Clock clock
    ) {
        this.properties = properties;
        this.redisTemplateProvider = redisTemplateProvider;
        this.clock = clock;
    }

    public <T> T execute(Supplier<T> operation, T fallbackValue) {
        if (!properties.getCache().isRedisEnabled()) {
            return fallbackValue;
        }
        StringRedisTemplate template = redisTemplateProvider.getIfAvailable();
        if (template == null) {
            return fallbackValue;
        }
        Instant now = clock.instant();
        if (now.isBefore(openUntil.get())) {
            return fallbackValue;
        }
        try {
            return operation.get();
        } catch (Exception ex) {
            openUntil.set(now.plus(properties.getCache().getRedisFailureBackoff()));
            log.warn("Redis unavailable; backing off for {}: {}", properties.getCache().getRedisFailureBackoff(), ex.getMessage());
            return fallbackValue;
        }
    }

    public StringRedisTemplate getTemplateIfAvailable() {
        if (!properties.getCache().isRedisEnabled()) {
            return null;
        }
        if (clock.instant().isBefore(openUntil.get())) {
            return null;
        }
        return redisTemplateProvider.getIfAvailable();
    }
}
