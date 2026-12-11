package com.notification.main.infrastructure.concurrency;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded per-key sliding-window rate limiter preventing outbound provider floods and API abuse.
 */
@Component
public class SlidingWindowRateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_TRACKED_KEYS = 20_000;

    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    public SlidingWindowRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public boolean tryAcquire(String bucketKey, int maxPerMinute) {
        if (maxPerMinute <= 0) {
            return true;
        }
        if (windows.size() > MAX_TRACKED_KEYS) {
            windows.clear();
        }
        long nowMs = Instant.now(clock).toEpochMilli();
        long cutoff = nowMs - WINDOW_MILLIS;

        Deque<Long> deque = windows.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && deque.peekFirst() <= cutoff) {
                deque.pollFirst();
            }
            if (deque.size() >= maxPerMinute) {
                return false;
            }
            deque.addLast(nowMs);
            return true;
        }
    }
}
