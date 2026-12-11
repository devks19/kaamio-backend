package com.gateway.main.infrastructure.error;

import com.gateway.main.infrastructure.observability.GatewayMetrics;
import com.gateway.main.shared.exception.ErrorCode;
import com.gateway.main.shared.response.GatewayErrorResponseWriter;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.netty.channel.ConnectTimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.cloud.gateway.support.NotFoundException;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.MethodNotAllowedException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

/**
 * Global reactive exception handler formatting all gateway/load-balancer/routing failures
 * into the platform's ApiResponse error contract without leaking internal hostnames or stack traces.
 */
@Slf4j
@Component
@Order(-2)
@RequiredArgsConstructor
public class GatewayErrorWebExceptionHandler implements ErrorWebExceptionHandler {

    private final GatewayErrorResponseWriter errorWriter;
    private final GatewayMetrics metrics;

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }

        if (ex instanceof NotFoundException nfe) {
            // Spring Cloud Gateway throws NotFoundException with 503 when Eureka/LoadBalancer has 0 instances
            HttpStatusCode status = nfe.getStatusCode();
            if (status.value() == HttpStatus.SERVICE_UNAVAILABLE.value()) {
                metrics.recordRoutingFailure("discovery", ErrorCode.SERVICE_UNAVAILABLE.getCode());
                return errorWriter.writeError(
                        exchange,
                        ErrorCode.SERVICE_UNAVAILABLE,
                        "Requested service is currently unavailable in service discovery"
                );
            }
            return errorWriter.writeError(exchange, ErrorCode.NOT_FOUND, "Requested API route was not found");
        }

        if (ex instanceof MethodNotAllowedException) {
            return errorWriter.writeError(exchange, ErrorCode.METHOD_NOT_ALLOWED, "HTTP method is not allowed for this route");
        }

        if (hasCause(ex, TimeoutException.class)
                || hasCause(ex, io.netty.handler.timeout.ReadTimeoutException.class)
                || hasCause(ex, ConnectTimeoutException.class)) {
            metrics.recordRoutingFailure("downstream", ErrorCode.GATEWAY_TIMEOUT.getCode());
            return errorWriter.writeError(exchange, ErrorCode.GATEWAY_TIMEOUT, "Upstream service timed out while processing request");
        }

        if (hasCause(ex, CallNotPermittedException.class) || hasCause(ex, ConnectException.class)) {
            metrics.recordRoutingFailure("downstream", ErrorCode.SERVICE_UNAVAILABLE.getCode());
            return errorWriter.writeError(exchange, ErrorCode.SERVICE_UNAVAILABLE, "Requested service is temporarily unavailable");
        }

        if (ex instanceof ResponseStatusException rse) {
            int code = rse.getStatusCode().value();
            if (code == HttpStatus.NOT_FOUND.value()) {
                return errorWriter.writeError(exchange, ErrorCode.NOT_FOUND, "Requested API route was not found");
            }
            if (code == HttpStatus.CONTENT_TOO_LARGE.value()) {
                return errorWriter.writeError(exchange, ErrorCode.PAYLOAD_TOO_LARGE, "Request payload exceeds maximum allowed size");
            }
            if (code == HttpStatus.SERVICE_UNAVAILABLE.value()) {
                return errorWriter.writeError(exchange, ErrorCode.SERVICE_UNAVAILABLE, "Requested service is temporarily unavailable");
            }
            if (code == HttpStatus.GATEWAY_TIMEOUT.value()) {
                return errorWriter.writeError(exchange, ErrorCode.GATEWAY_TIMEOUT, "Upstream service timed out");
            }
            if (code == HttpStatus.BAD_GATEWAY.value()) {
                return errorWriter.writeError(exchange, ErrorCode.BAD_GATEWAY, "Upstream service returned an invalid gateway response");
            }
        }

        log.error("Unhandled gateway exception on path={}: {}", errorWriter.resolveOriginalPath(exchange), ex.getMessage());
        metrics.recordRoutingFailure("gateway", ErrorCode.INTERNAL_ERROR.getCode());
        return errorWriter.writeError(exchange, ErrorCode.INTERNAL_ERROR, "An unexpected gateway error occurred");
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
