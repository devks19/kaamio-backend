package com.gateway.main.infrastructure.ratelimit;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.infrastructure.security.ReactiveRedisGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Atomic Lua fixed-window Redis rate limiter with automatic bounded key TTL and
 * size-bounded in-memory fallback for fail-open policies.
 */
@Slf4j
@Service
public class RedisSlidingWindowRateLimiter {

    private static final DefaultRedisScript<List> RATE_LIMIT_SCRIPT = new DefaultRedisScript<>(
            """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
            end
            local ttl = redis.call('TTL', KEYS[1])
            return {current, ttl}
            """,
            List.class
    );

    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;
    private final GatewayProperties properties;
    private final Clock clock;
    private final ReactiveRedisGuard redisGuard;
    private final Map<String, LocalWindowBucket> boundedLocalFallback;

    public RedisSlidingWindowRateLimiter(
            ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider,
            GatewayProperties properties,
            Clock clock
    ) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.properties = properties;
        this.clock = clock;
        this.redisGuard = new ReactiveRedisGuard(clock);
        int maxEntries = Math.max(properties.getRateLimit().getLocalCacheMaxEntries(), 100);
        this.boundedLocalFallback = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, LocalWindowBucket> eldest) {
                return size() > maxEntries;
            }
        });
    }

    public Mono<RateLimitDecision> checkLimit(
            String policyName,
            String clientKey,
            GatewayProperties.RateLimitPolicy policy
    ) {
        int limit = Math.max(policy.getLimit(), 1);
        int windowSeconds = Math.max(policy.getWindowSeconds(), 1);
        long epochSeconds = clock.instant().getEpochSecond();
        long bucket = epochSeconds / windowSeconds;
        long resetSeconds = Math.max(1L, ((bucket + 1L) * windowSeconds) - epochSeconds);
        String redisKey = properties.getRateLimit().getKeyPrefix() + policyName + ":" + clientKey + ":" + bucket;

        GatewayProperties.RateLimitProperties rlProps = properties.getRateLimit();
        ReactiveStringRedisTemplate redis = rlProps.isRedisEnabled() ? redisTemplateProvider.getIfAvailable() : null;

        if (redis == null) {
            return Mono.just(checkLocalFallback(redisKey, limit, resetSeconds, windowSeconds));
        }

        if (redisGuard.isCircuitOpen()) {
            return handleRedisUnavailable(redisKey, policyName, policy, limit, resetSeconds, windowSeconds);
        }

        String ttlSecondsArg = String.valueOf(windowSeconds + 5);
        return redis.execute(RATE_LIMIT_SCRIPT, List.of(redisKey), List.of(ttlSecondsArg))
                .next()
                .timeout(rlProps.getRedisTimeout())
                .map(rawList -> {
                    redisGuard.recordSuccess();
                    long count = toLong(rawList, 0, 1L);
                    long ttl = Math.max(toLong(rawList, 1, resetSeconds), 1L);
                    boolean allowed = count <= limit;
                    int remaining = (int) Math.max(0L, limit - count);
                    return new RateLimitDecision(allowed, false, policyName, limit, remaining, ttl);
                })
                .defaultIfEmpty(RateLimitDecision.allowed(policyName, limit, limit - 1, resetSeconds))
                .onErrorResume(ex -> {
                    redisGuard.recordFailure(rlProps.getRedisFailureBackoff());
                    log.warn("Redis rate limit check failed for policy={} key={}: {}", policyName, clientKey, ex.getMessage());
                    return handleRedisUnavailable(redisKey, policyName, policy, limit, resetSeconds, windowSeconds);
                });
    }

    private Mono<RateLimitDecision> handleRedisUnavailable(
            String redisKey,
            String policyName,
            GatewayProperties.RateLimitPolicy policy,
            int limit,
            long resetSeconds,
            int windowSeconds
    ) {
        if (policy.isFailClosed()) {
            return Mono.just(RateLimitDecision.failClosedUnavailable(policyName, limit, resetSeconds));
        }
        return Mono.just(checkLocalFallback(redisKey, limit, resetSeconds, windowSeconds));
    }

    private RateLimitDecision checkLocalFallback(String key, int limit, long resetSeconds, int windowSeconds) {
        long nowSec = clock.instant().getEpochSecond();
        LocalWindowBucket bucket;
        synchronized (boundedLocalFallback) {
            bucket = boundedLocalFallback.get(key);
            if (bucket == null || bucket.expiresAtEpochSec() <= nowSec) {
                bucket = new LocalWindowBucket(new AtomicInteger(0), nowSec + windowSeconds + 5);
                boundedLocalFallback.put(key, bucket);
            }
        }
        int count = bucket.counter().incrementAndGet();
        boolean allowed = count <= limit;
        int remaining = Math.max(0, limit - count);
        return new RateLimitDecision(allowed, false, "", limit, remaining, resetSeconds);
    }

    private long toLong(List<?> values, int index, long fallback) {
        if (values == null || values.size() <= index || values.get(index) == null) {
            return fallback;
        }
        Object item = values.get(index);
        if (item instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(item.toString());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private record LocalWindowBucket(AtomicInteger counter, long expiresAtEpochSec) {
    }

    public record RateLimitDecision(
            boolean allowed,
            boolean failClosedOutage,
            String policyName,
            int limit,
            int remaining,
            long resetAfterSeconds
    ) {
        public static RateLimitDecision allowed(String policyName, int limit, int remaining, long resetAfterSeconds) {
            return new RateLimitDecision(true, false, policyName, limit, remaining, resetAfterSeconds);
        }

        public static RateLimitDecision failClosedUnavailable(String policyName, int limit, long resetAfterSeconds) {
            return new RateLimitDecision(false, true, policyName, limit, 0, resetAfterSeconds);
        }
    }
}
