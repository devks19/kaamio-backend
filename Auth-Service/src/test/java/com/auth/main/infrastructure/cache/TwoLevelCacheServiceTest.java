package com.auth.main.infrastructure.cache;

import com.auth.main.infrastructure.config.AuthProperties;
import com.auth.main.infrastructure.security.UserSecurityContextResolver.ResolvedSecuritySnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TwoLevelCacheServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void preventsCacheStampedeUnderConcurrentMissesAndServesSubsequentL1Hit() throws Exception {
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);

        TwoLevelCacheService cacheService = new TwoLevelCacheService(
                new AuthProperties(),
                redisProvider,
                new ObjectMapper()
        );

        AtomicInteger dbCalls = new AtomicInteger(0);
        int threads = 8;
        CountDownLatch startGate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            Callable<ResolvedSecuritySnapshot> task = () -> {
                startGate.await();
                return cacheService.getOrLoad(
                        "auth:user:perms:v1:test-user",
                        ResolvedSecuritySnapshot.class,
                        Duration.ofMinutes(15),
                        0,
                        () -> {
                            dbCalls.incrementAndGet();
                            return new ResolvedSecuritySnapshot(true, Set.of("ROLE_CUSTOMER"), Set.of("auth:self:manage"), 10);
                        }
                );
            };

            java.util.List<Future<ResolvedSecuritySnapshot>> futures = new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(task));
            }
            startGate.countDown();
            for (Future<ResolvedSecuritySnapshot> future : futures) {
                assertEquals(Set.of("ROLE_CUSTOMER"), future.get().roles());
            }
        }

        assertEquals(1, dbCalls.get());
    }

    @SuppressWarnings("unchecked")
    @Test
    void fallsBackGracefullyWhenRedisThrowsException() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("Redis down"));
        when(redisTemplate.delete(anyString())).thenThrow(new RuntimeException("Redis down"));

        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);

        TwoLevelCacheService cacheService = new TwoLevelCacheService(
                new AuthProperties(),
                redisProvider,
                new ObjectMapper()
        );

        ResolvedSecuritySnapshot loaded = cacheService.getOrLoad(
                "auth:user:perms:v1:fallback",
                ResolvedSecuritySnapshot.class,
                Duration.ofMinutes(10),
                0,
                () -> new ResolvedSecuritySnapshot(true, Set.of("ROLE_ADMIN"), Set.of("auth:role:read"), 80)
        );
        assertEquals(Set.of("ROLE_ADMIN"), loaded.roles());

        // Eviction still clears L1 cleanly even if Redis throws
        cacheService.evict("auth:user:perms:v1:fallback");
        when(valueOps.get(any())).thenReturn(null);
        AtomicInteger reloadCount = new AtomicInteger(0);
        cacheService.getOrLoad(
                "auth:user:perms:v1:fallback",
                ResolvedSecuritySnapshot.class,
                Duration.ofMinutes(10),
                0,
                () -> {
                    reloadCount.incrementAndGet();
                    return loaded;
                }
        );
        assertEquals(1, reloadCount.get());
        // Verify circuit breaker tripped: valueOps.get should only have been attempted once during initial miss
        verify(valueOps, times(1)).get(anyString());
    }

    @SuppressWarnings("unchecked")
    @Test
    void circuitBreakerSkipsDeadRedisUntilBackoffExpires() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("Redis timeout"));

        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);

        Instant[] now = new Instant[]{Instant.parse("2026-12-08T12:00:00Z")};
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override
            public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override
            public Instant instant() { return now[0]; }
        };

        AuthProperties props = new AuthProperties();
        props.getCache().setRedisFailureBackoff(Duration.ofSeconds(10));
        RedisFallbackGuard guard = new RedisFallbackGuard(props, redisProvider, mutableClock);
        TwoLevelCacheService cacheService = new TwoLevelCacheService(props, guard, new ObjectMapper());

        cacheService.getIfPresent("k1", String.class);
        cacheService.getIfPresent("k2", String.class);
        verify(valueOps, times(1)).get(anyString());

        now[0] = now[0].plusSeconds(11);
        cacheService.getIfPresent("k3", String.class);
        verify(valueOps, times(2)).get(anyString());
    }
}
