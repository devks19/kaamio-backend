package com.auth.main.infrastructure.cache;

import com.auth.main.shared.constants.CacheConstants;
import com.auth.main.shared.exception.RateLimitExceededException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed-window rate limiter backed by Redis with a bounded Caffeine fallback
 * so auth endpoints remain protected even if Redis is temporarily unreachable.
 */
@Service
public class RateLimiterService {

    private final RedisFallbackGuard redisFallbackGuard;
    private final Cache<String, AtomicInteger> fallbackCounters;

    public RateLimiterService(RedisFallbackGuard redisFallbackGuard) {
        this.redisFallbackGuard = redisFallbackGuard;
        this.fallbackCounters = Caffeine.newBuilder()
                .maximumSize(50_000)
                .expireAfterWrite(Duration.ofMinutes(15))
                .build();
    }

    public void checkAndIncrement(String bucket, String subject, int maxRequests, Duration window) {
        String key = CacheConstants.RATE_LIMIT_PREFIX + bucket + ":" + subject;
        long count = incrementRedisOrFallback(key, window);
        if (count > maxRequests) {
            throw new RateLimitExceededException("Too many requests. Please wait before trying again.");
        }
    }

    private long incrementRedisOrFallback(String key, Duration window) {
        StringRedisTemplate redis = redisFallbackGuard.activeRedisOrNull();
        if (redis != null) {
            try {
                Long value = redis.opsForValue().increment(key);
                if (value != null && value == 1L) {
                    redis.expire(key, window);
                }
                if (value != null) {
                    return value;
                }
            } catch (Exception ex) {
                redisFallbackGuard.recordFailure("rate-limit", ex);
            }
        }
        AtomicInteger counter = fallbackCounters.get(key, k -> new AtomicInteger(0));
        return counter != null ? counter.incrementAndGet() : 1L;
    }
}
