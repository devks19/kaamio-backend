package com.gateway.main.infrastructure.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class GatewayMetrics {

    private final MeterRegistry meterRegistry;

    public GatewayMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordRequest(String routeId, String serviceId, String method, int statusCode, long durationNanos) {
        String outcome = outcomeBucket(statusCode);
        Counter.builder("kaamio.gateway.requests")
                .tag("route", safe(routeId))
                .tag("service", safe(serviceId))
                .tag("method", safe(method))
                .tag("status", String.valueOf(statusCode))
                .tag("outcome", outcome)
                .register(meterRegistry)
                .increment();

        Timer.builder("kaamio.gateway.route.latency")
                .tag("route", safe(routeId))
                .tag("service", safe(serviceId))
                .tag("method", safe(method))
                .tag("outcome", outcome)
                .register(meterRegistry)
                .record(durationNanos, TimeUnit.NANOSECONDS);
    }

    public void recordDownstreamLatency(String routeId, String serviceId, long durationNanos) {
        Timer.builder("kaamio.gateway.downstream.latency")
                .tag("route", safe(routeId))
                .tag("service", safe(serviceId))
                .register(meterRegistry)
                .record(durationNanos, TimeUnit.NANOSECONDS);
    }

    public void recordRateLimitRejection(String policy, String reason) {
        Counter.builder("kaamio.gateway.ratelimit.rejections")
                .tag("policy", safe(policy))
                .tag("reason", safe(reason))
                .register(meterRegistry)
                .increment();
    }

    public void recordRoutingFailure(String serviceId, String errorCode) {
        Counter.builder("kaamio.gateway.routing.failures")
                .tag("service", safe(serviceId))
                .tag("errorCode", safe(errorCode))
                .register(meterRegistry)
                .increment();
    }

    private String outcomeBucket(int status) {
        if (status >= 200 && status < 300) return "2xx";
        if (status >= 300 && status < 400) return "3xx";
        if (status >= 400 && status < 500) return "4xx";
        if (status >= 500) return "5xx";
        return "other";
    }

    private String safe(String val) {
        return (val == null || val.isBlank()) ? "unknown" : val;
    }
}
