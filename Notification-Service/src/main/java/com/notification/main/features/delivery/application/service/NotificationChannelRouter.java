package com.notification.main.features.delivery.application.service;

import com.notification.main.features.delivery.application.port.out.NotificationProviderPort;
import com.notification.main.features.notification.domain.enums.FailureClassification;
import com.notification.main.features.notification.domain.enums.NotificationChannel;
import com.notification.main.infrastructure.concurrency.SlidingWindowRateLimiter;
import com.notification.main.infrastructure.config.NotificationProperties;
import com.notification.main.infrastructure.observability.NotificationMetrics;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * Selects the configured provider adapter for each channel while enforcing rate limits and latency metrics.
 */
@Service
@RequiredArgsConstructor
public class NotificationChannelRouter {

    private final List<NotificationProviderPort> providers;
    private final SlidingWindowRateLimiter rateLimiter;
    private final NotificationProperties properties;
    private final NotificationMetrics metrics;

    public NotificationProviderPort.ProviderSendResult dispatch(NotificationProviderPort.ProviderSendCommand command) {
        NotificationProviderPort adapter = providers.stream()
                .filter(p -> p.supports(command.channel()))
                .findFirst()
                .orElse(null);
        if (adapter == null) {
            return NotificationProviderPort.ProviderSendResult.failure(
                    "NONE",
                    FailureClassification.PERMANENT_BAD_REQUEST,
                    "NO_PROVIDER_ADAPTER",
                    "No provider adapter registered for channel " + command.channel(),
                    0L
            );
        }

        int maxPerMin = command.channel() == NotificationChannel.EMAIL
                ? properties.getProviders().getEmail().getRateLimitPerMinute()
                : properties.getProviders().getSms().getRateLimitPerMinute();
        if (!rateLimiter.tryAcquire("provider:" + command.channel().name(), maxPerMin)) {
            return NotificationProviderPort.ProviderSendResult.failure(
                    adapter.providerName(),
                    FailureClassification.RATE_LIMITED,
                    "PROVIDER_RATE_LIMIT_GUARD",
                    "Local provider throughput limit reached for " + command.channel(),
                    0L
            );
        }

        NotificationProviderPort.ProviderSendResult result = adapter.send(command);
        metrics.recordProviderLatency(Duration.ofMillis(result.latencyMs()));
        return result;
    }
}
