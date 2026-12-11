package com.gateway.main.infrastructure.resilience;

import com.gateway.main.infrastructure.observability.GatewayMetrics;
import com.gateway.main.shared.constants.GatewayConstants;
import com.gateway.main.shared.exception.ErrorCode;
import com.gateway.main.shared.response.GatewayErrorResponseWriter;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.concurrent.TimeoutException;

/**
 * Local circuit-breaker fallback endpoint returning contract-compliant ApiResponse envelopes
 * for gateway-level timeouts and downstream service outages without masking genuine 4xx/5xx domain errors.
 */
@RestController
@RequiredArgsConstructor
public class GatewayFallbackController {

    private final GatewayErrorResponseWriter errorWriter;
    private final GatewayMetrics metrics;

    @RequestMapping("/__gateway/fallback/{serviceName}")
    public Mono<Void> handleFallback(@PathVariable String serviceName, ServerWebExchange exchange) {
        restoreOriginalPathIfPresent(exchange);
        Throwable cause = exchange.getAttribute(ServerWebExchangeUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR);

        if (hasCause(cause, TimeoutException.class)
                || hasCause(cause, io.netty.handler.timeout.ReadTimeoutException.class)) {
            metrics.recordRoutingFailure(serviceName, ErrorCode.GATEWAY_TIMEOUT.getCode());
            return errorWriter.writeError(
                    exchange,
                    ErrorCode.GATEWAY_TIMEOUT,
                    "Upstream service timed out while processing your request"
            );
        }

        if (hasCause(cause, CallNotPermittedException.class)) {
            metrics.recordRoutingFailure(serviceName, ErrorCode.SERVICE_UNAVAILABLE.getCode());
            return errorWriter.writeError(
                    exchange,
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "Requested service is temporarily unavailable"
            );
        }

        String msg = cause != null && cause.getMessage() != null && cause.getMessage().contains("502")
                ? "Upstream service returned an invalid gateway response"
                : "Requested service is temporarily unavailable";
        ErrorCode code = msg.contains("invalid gateway") ? ErrorCode.BAD_GATEWAY : ErrorCode.SERVICE_UNAVAILABLE;
        metrics.recordRoutingFailure(serviceName, code.getCode());
        return errorWriter.writeError(exchange, code, msg);
    }

    private void restoreOriginalPathIfPresent(ServerWebExchange exchange) {
        Object existing = exchange.getAttribute(GatewayConstants.ATTR_ORIGINAL_PATH);
        if (existing instanceof String s && !s.startsWith("/__gateway/fallback")) {
            return;
        }
        LinkedHashSet<URI> originalUris = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ORIGINAL_REQUEST_URL_ATTR);
        if (originalUris != null && !originalUris.isEmpty()) {
            URI first = originalUris.iterator().next();
            if (first.getRawPath() != null) {
                exchange.getAttributes().put(GatewayConstants.ATTR_ORIGINAL_PATH, first.getRawPath());
            }
        }
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> targetType) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 12) {
            if (targetType.isInstance(current)) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }
}
