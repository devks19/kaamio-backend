package com.employee.main.infrastructure.cache;

import com.employee.main.infrastructure.config.EmployeeProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TwoLevelCacheServiceTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private EmployeeProperties properties;
    private TwoLevelCacheService cacheService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        properties = new EmployeeProperties();
        properties.getCache().setRedisEnabled(true);
        properties.getCache().setRedisFailureBackoff(Duration.ofSeconds(15));

        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(redisTemplate);

        RedisFallbackGuard guard = new RedisFallbackGuard(
                properties, provider, Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC)
        );
        cacheService = new TwoLevelCacheService(properties, guard, new ObjectMapper());
    }

    @Test
    void loadsOnceCachesInL1AndL2AndEvictsBoth() {
        AtomicInteger dbLoads = new AtomicInteger(0);

        String v1 = cacheService.getOrLoad("employee:k1", String.class, Duration.ofMinutes(5), 0, () -> {
            dbLoads.incrementAndGet();
            return "cached-value";
        });
        String v2 = cacheService.getOrLoad("employee:k1", String.class, Duration.ofMinutes(5), 0, () -> {
            dbLoads.incrementAndGet();
            return "should-not-hit-db";
        });

        assertThat(v1).isEqualTo("cached-value");
        assertThat(v2).isEqualTo("cached-value");
        assertThat(dbLoads.get()).isEqualTo(1);
        verify(valueOps, times(1)).set(eq("employee:k1"), any(), eq(Duration.ofMinutes(5)));

        cacheService.evict("employee:k1");
        verify(redisTemplate, times(1)).delete("employee:k1");
    }

    @Test
    void opensBoundedCircuitBackoffWhenRedisFails() {
        when(valueOps.get("employee:down")).thenThrow(new RedisConnectionFailureException("connection refused"));

        String first = cacheService.getOrLoad("employee:down", String.class, Duration.ofMinutes(5), 0, () -> "db-result");
        String second = cacheService.getIfPresent("employee:down", String.class);
        String missingKey = cacheService.getIfPresent("employee:down-2", String.class);

        assertThat(first).isEqualTo("db-result");
        assertThat(second).isEqualTo("db-result");
        assertThat(missingKey).isNull();
        verify(valueOps, times(1)).get("employee:down");
        verify(valueOps, times(0)).get("employee:down-2");
    }
}
