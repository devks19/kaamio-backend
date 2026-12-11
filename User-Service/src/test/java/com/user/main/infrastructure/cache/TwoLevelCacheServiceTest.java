package com.user.main.infrastructure.cache;

import com.user.main.infrastructure.config.UserProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TwoLevelCacheServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void preventsStampedeUnderConcurrentMissesAndSupportsPrefixEviction() throws Exception {
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        TwoLevelCacheService cacheService = new TwoLevelCacheService(
                new UserProperties(),
                provider,
                new ObjectMapper()
        );

        AtomicInteger loaderCalls = new AtomicInteger(0);
        int threads = 8;
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            Callable<String> task = () -> {
                gate.await();
                return cacheService.getOrLoad("user:profile:v1:123", String.class, Duration.ofMinutes(5), 0, () -> {
                    loaderCalls.incrementAndGet();
                    return "cached-profile";
                });
            };
            java.util.List<Future<String>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(task));
            }
            gate.countDown();
            for (Future<String> future : futures) {
                assertEquals("cached-profile", future.get());
            }
        }

        assertEquals(1, loaderCalls.get());

        cacheService.evictL1Prefix("user:profile:v1:");
        assertNull(cacheService.getIfPresent("user:profile:v1:123", String.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void circuitBreakerSkipsDeadRedisUntilBackoffExpires() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("Redis unreachable"));

        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(redisTemplate);

        Instant[] now = new Instant[]{Instant.parse("2026-12-08T12:00:00Z")};
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override
            public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override
            public Instant instant() { return now[0]; }
        };

        UserProperties props = new UserProperties();
        props.getCache().setRedisFailureBackoff(Duration.ofSeconds(15));
        RedisFallbackGuard guard = new RedisFallbackGuard(props, provider, mutableClock);
        TwoLevelCacheService cacheService = new TwoLevelCacheService(props, guard, new ObjectMapper());

        // First call trips circuit breaker
        assertNull(cacheService.getIfPresent("k1", String.class));
        // Subsequent calls during backoff window skip Redis completely
        assertNull(cacheService.getIfPresent("k2", String.class));
        assertNull(cacheService.getIfPresent("k3", String.class));
        verify(valueOps, times(1)).get(anyString());

        // After backoff expires, Redis is probed again
        now[0] = now[0].plusSeconds(16);
        assertNull(cacheService.getIfPresent("k4", String.class));
        verify(valueOps, times(2)).get(anyString());
    }
}
