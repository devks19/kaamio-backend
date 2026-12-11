package com.notification.main.infrastructure.cache;

import com.notification.main.infrastructure.config.NotificationProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

@Service
public class TwoLevelCacheService {

    private final Cache<String, Object> localCache;
    private final RedisFallbackGuard redisFallbackGuard;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Object> keyLocks = new ConcurrentHashMap<>();

    @Autowired
    public TwoLevelCacheService(
            NotificationProperties properties,
            RedisFallbackGuard redisFallbackGuard,
            ObjectMapper objectMapper
    ) {
        this.localCache = Caffeine.newBuilder()
                .maximumSize(properties.getCache().getL1MaxSize())
                .expireAfterWrite(Duration.ofMinutes(5))
                .build();
        this.redisFallbackGuard = redisFallbackGuard;
        this.objectMapper = objectMapper;
    }

    public <T> T getIfPresent(String key, Class<T> type) {
        Object l1 = localCache.getIfPresent(key);
        if (type.isInstance(l1)) {
            return type.cast(l1);
        }
        T l2 = readFromRedis(key, type);
        if (l2 != null) {
            localCache.put(key, l2);
        }
        return l2;
    }

    public <T> T getOrLoad(String key, Class<T> type, Duration redisTtl, int jitterSeconds, Supplier<T> loader) {
        Object l1 = localCache.getIfPresent(key);
        if (type.isInstance(l1)) {
            return type.cast(l1);
        }
        T l2 = readFromRedis(key, type);
        if (l2 != null) {
            localCache.put(key, l2);
            return l2;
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
                T loaded = loader.get();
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
        if (value == null) {
            return;
        }
        localCache.put(key, value);
        StringRedisTemplate template = redisFallbackGuard.getTemplateIfAvailable();
        if (template == null) {
            return;
        }
        Duration effectiveTtl = jitterSeconds > 0
                ? redisTtl.plusSeconds(ThreadLocalRandom.current().nextInt(jitterSeconds + 1))
                : redisTtl;
        redisFallbackGuard.execute(() -> {
            template.opsForValue().set(key, objectMapper.writeValueAsString(value), effectiveTtl);
            return true;
        }, false);
    }

    public void evict(String key) {
        localCache.invalidate(key);
        StringRedisTemplate template = redisFallbackGuard.getTemplateIfAvailable();
        if (template == null) {
            return;
        }
        redisFallbackGuard.execute(() -> template.delete(key), false);
    }

    public void evictL1Prefix(String prefix) {
        localCache.asMap().keySet().removeIf(k -> k.startsWith(prefix));
    }

    private <T> T readFromRedis(String key, Class<T> type) {
        StringRedisTemplate template = redisFallbackGuard.getTemplateIfAvailable();
        if (template == null) {
            return null;
        }
        String raw = redisFallbackGuard.execute(() -> template.opsForValue().get(key), null);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, type);
        } catch (Exception ex) {
            return null;
        }
    }
}
