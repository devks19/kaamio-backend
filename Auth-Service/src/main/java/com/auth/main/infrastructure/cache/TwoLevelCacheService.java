package com.auth.main.infrastructure.cache;

import com.auth.main.infrastructure.config.AuthProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * Two-level Cache-Aside (L1 Caffeine + L2 Redis) with:
 * - Per-key stampede protection
 * - TTL jitter
 * - Bounded fallback to L1/DB when Redis is unavailable
 */
@Slf4j
@Service
public class TwoLevelCacheService {

    private final Cache<String, Object> localCache;
    private final RedisFallbackGuard redisFallbackGuard;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Object> keyLocks = new ConcurrentHashMap<>();

    @Autowired
    public TwoLevelCacheService(
            AuthProperties authProperties,
            RedisFallbackGuard redisFallbackGuard,
            ObjectMapper objectMapper
    ) {
        this.localCache = Caffeine.newBuilder()
                .maximumSize(authProperties.getCache().getL1MaxSize())
                .expireAfterWrite(Duration.ofMinutes(5))
                .build();
        this.redisFallbackGuard = redisFallbackGuard;
        this.objectMapper = objectMapper;
    }

    public TwoLevelCacheService(
            AuthProperties authProperties,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper
    ) {
        this(authProperties, new RedisFallbackGuard(authProperties, redisTemplateProvider, Clock.systemUTC()), objectMapper);
    }

    public <T> T getIfPresent(String key, Class<T> type) {
        Object l1Value = localCache.getIfPresent(key);
        if (type.isInstance(l1Value)) {
            return type.cast(l1Value);
        }
        T l2Value = readFromRedis(key, type);
        if (l2Value != null) {
            localCache.put(key, l2Value);
        }
        return l2Value;
    }

    public <T> T getOrLoad(
            String key,
            Class<T> type,
            Duration redisTtl,
            int jitterSeconds,
            Supplier<T> dbLoader
    ) {
        Object l1Value = localCache.getIfPresent(key);
        if (type.isInstance(l1Value)) {
            return type.cast(l1Value);
        }

        T l2Value = readFromRedis(key, type);
        if (l2Value != null) {
            localCache.put(key, l2Value);
            return l2Value;
        }

        Object lock = keyLocks.computeIfAbsent(key, k -> new Object());
        try {
            synchronized (lock) {
                Object recheckL1 = localCache.getIfPresent(key);
                if (type.isInstance(recheckL1)) {
                    return type.cast(recheckL1);
                }

                T recheckL2 = readFromRedis(key, type);
                if (recheckL2 != null) {
                    localCache.put(key, recheckL2);
                    return recheckL2;
                }

                T loaded = dbLoader.get();
                if (loaded != null) {
                    put(key, loaded, redisTtl, jitterSeconds);
                }
                return loaded;
            }
        } finally {
            keyLocks.remove(key, lock);
        }
    }

    public void put(String key, Object value, Duration redisTtl, int jitterSeconds) {
        localCache.put(key, value);
        StringRedisTemplate redis = redisFallbackGuard.activeRedisOrNull();
        if (redis == null) {
            return;
        }
        try {
            String serialized = objectMapper.writeValueAsString(value);
            Duration effectiveTtl = applyJitter(redisTtl, jitterSeconds);
            redis.opsForValue().set(key, serialized, effectiveTtl);
        } catch (Exception ex) {
            redisFallbackGuard.recordFailure("cache-put", ex);
        }
    }

    public void evict(String key) {
        localCache.invalidate(key);
        StringRedisTemplate redis = redisFallbackGuard.activeRedisOrNull();
        if (redis == null) {
            return;
        }
        try {
            redis.delete(key);
        } catch (Exception ex) {
            redisFallbackGuard.recordFailure("cache-evict", ex);
        }
    }

    public void evictAll(Iterable<String> keys) {
        for (String key : keys) {
            localCache.invalidate(key);
        }
        StringRedisTemplate redis = redisFallbackGuard.activeRedisOrNull();
        if (redis == null) {
            return;
        }
        try {
            java.util.List<String> keyList = new java.util.ArrayList<>();
            keys.forEach(keyList::add);
            if (!keyList.isEmpty()) {
                redis.delete(keyList);
            }
        } catch (Exception ex) {
            redisFallbackGuard.recordFailure("cache-evict-all", ex);
        }
    }

    public void setFlag(String key, String value, Duration ttl) {
        localCache.put(key, value);
        StringRedisTemplate redis = redisFallbackGuard.activeRedisOrNull();
        if (redis == null) {
            return;
        }
        try {
            redis.opsForValue().set(key, value, ttl);
        } catch (Exception ex) {
            redisFallbackGuard.recordFailure("flag-set", ex);
        }
    }

    public boolean hasFlag(String key) {
        if (localCache.getIfPresent(key) != null) {
            return true;
        }
        StringRedisTemplate redis = redisFallbackGuard.activeRedisOrNull();
        if (redis == null) {
            return false;
        }
        try {
            Boolean exists = redis.hasKey(key);
            if (Boolean.TRUE.equals(exists)) {
                localCache.put(key, Boolean.TRUE);
                return true;
            }
            return false;
        } catch (Exception ex) {
            redisFallbackGuard.recordFailure("flag-lookup", ex);
            return false;
        }
    }

    private <T> T readFromRedis(String key, Class<T> type) {
        StringRedisTemplate redis = redisFallbackGuard.activeRedisOrNull();
        if (redis == null) {
            return null;
        }
        try {
            String raw = redis.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                return null;
            }
            return objectMapper.readValue(raw, type);
        } catch (Exception ex) {
            redisFallbackGuard.recordFailure("cache-read", ex);
            return null;
        }
    }

    private Duration applyJitter(Duration baseTtl, int maxJitterSeconds) {
        if (maxJitterSeconds <= 0) {
            return baseTtl;
        }
        int jitter = ThreadLocalRandom.current().nextInt(0, maxJitterSeconds + 1);
        return baseTtl.plusSeconds(jitter);
    }
}
