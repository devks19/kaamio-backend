package com.notification.main.features.notification.domain.policy;

import com.notification.main.features.notification.domain.enums.FailureClassification;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pure exponential backoff with bounded delays and randomized jitter.
 */
public final class RetryPolicy {

    private RetryPolicy() {
    }

    public static boolean shouldRetry(
            FailureClassification classification,
            int attemptCount,
            int maxAttempts
    ) {
        if (classification == null || !classification.isRetriable()) {
            return false;
        }
        return attemptCount < Math.max(maxAttempts, 1);
    }

    public static Duration computeBackoffDelay(
            int attemptNumber,
            long initialSeconds,
            long maxSeconds,
            double multiplier,
            double jitterRatio
    ) {
        double raw = Math.max(initialSeconds, 1) * Math.pow(Math.max(multiplier, 1.0), Math.max(attemptNumber - 1, 0));
        double bounded = Math.min(raw, Math.max(maxSeconds, 1));
        double boundedJitter = Math.min(Math.max(jitterRatio, 0.0), 0.5);
        double factor = 1.0 - boundedJitter + (ThreadLocalRandom.current().nextDouble() * 2.0 * boundedJitter);
        long seconds = Math.max(1L, Math.round(bounded * factor));
        return Duration.ofSeconds(Math.min(seconds, maxSeconds));
    }
}
