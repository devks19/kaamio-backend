package com.notification.main.infrastructure.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Central Micrometer metrics for Notification Service delivery throughput, latency, retries, and DLQ tracking.
 */
@Component
public class NotificationMetrics {

    private final Counter acceptedCounter;
    private final Counter processedCounter;
    private final Counter deliveredCounter;
    private final Counter failedCounter;
    private final Counter retriedCounter;
    private final Counter dlqCounter;
    private final Timer queueLatencyTimer;
    private final Timer providerLatencyTimer;
    private final AtomicLong pendingGaugeValue = new AtomicLong(0);

    public NotificationMetrics(MeterRegistry meterRegistry) {
        this.acceptedCounter = meterRegistry.counter("notification.accepted");
        this.processedCounter = meterRegistry.counter("notification.processed");
        this.deliveredCounter = meterRegistry.counter("notification.delivered");
        this.failedCounter = meterRegistry.counter("notification.failed");
        this.retriedCounter = meterRegistry.counter("notification.retried");
        this.dlqCounter = meterRegistry.counter("notification.dlq");
        this.queueLatencyTimer = meterRegistry.timer("notification.queue.latency");
        this.providerLatencyTimer = meterRegistry.timer("notification.provider.latency");
        meterRegistry.gauge("notification.pending.count", pendingGaugeValue);
    }

    public void incrementAccepted() { acceptedCounter.increment(); }
    public void incrementProcessed() { processedCounter.increment(); }
    public void incrementDelivered() { deliveredCounter.increment(); }
    public void incrementFailed() { failedCounter.increment(); }
    public void incrementRetried() { retriedCounter.increment(); }
    public void incrementDlq() { dlqCounter.increment(); }
    public void recordQueueLatency(Duration duration) { queueLatencyTimer.record(duration); }
    public void recordProviderLatency(Duration duration) { providerLatencyTimer.record(duration); }
    public void updatePendingCount(long pendingCount) { pendingGaugeValue.set(Math.max(pendingCount, 0)); }
}
