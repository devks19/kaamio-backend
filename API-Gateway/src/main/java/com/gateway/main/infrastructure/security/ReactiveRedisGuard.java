package com.gateway.main.infrastructure.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Shared non-blocking cooldown tracker to avoid hammering an unreachable Redis node on every request.
 */
public final class ReactiveRedisGuard {

    private final AtomicReference<Instant> circuitOpenUntil = new AtomicReference<>(Instant.EPOCH);
    private final Clock clock;

    public ReactiveRedisGuard(Clock clock) {
        this.clock = clock;
    }

    public boolean isCircuitOpen() {
        return clock.instant().isBefore(circuitOpenUntil.get());
    }

    public void recordFailure(Duration backoff) {
        if (backoff != null && !backoff.isZero() && !backoff.isNegative()) {
            circuitOpenUntil.set(clock.instant().plus(backoff));
        }
    }

    public void recordSuccess() {
        circuitOpenUntil.set(Instant.EPOCH);
    }
}
