package com.gateway.main.infrastructure.security;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.shared.constants.GatewayConstants;
import com.gateway.main.shared.exception.ErrorCode;
import com.gateway.main.shared.response.GatewayErrorResponseWriter;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * First-line perimeter filter: normalizes paths, strips spoofed identity/internal headers,
 * enforces request size caps without buffering payloads, and propagates trace/correlation IDs.
 */
@Component
@RequiredArgsConstructor
public class PathAndHeaderNormalizationWebFilter implements WebFilter, Ordered {

    private static final Pattern SAFE_TRACE_PATTERN = Pattern.compile("^[a-zA-Z0-9._:-]{1,64}$");

    private final GatewayProperties properties;
    private final RouteAccessPolicy routeAccessPolicy;
    private final GatewayErrorResponseWriter errorWriter;

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String rawPath = request.getURI().getRawPath();
        String normalizedPath = RouteAccessPolicy.normalizePath(rawPath);

        String traceId = sanitizeOrGenerate(request.getHeaders().getFirst(GatewayConstants.HEADER_TRACE_ID), null);
        String correlationId = sanitizeOrGenerate(request.getHeaders().getFirst(GatewayConstants.HEADER_CORRELATION_ID), traceId);

        exchange.getAttributes().put(GatewayConstants.ATTR_TRACE_ID, traceId);
        exchange.getAttributes().put(GatewayConstants.ATTR_CORRELATION_ID, correlationId);
        exchange.getAttributes().put(GatewayConstants.ATTR_ORIGINAL_PATH, rawPath != null ? rawPath : normalizedPath);
        exchange.getAttributes().put(GatewayConstants.ATTR_START_NANOS, System.nanoTime());

        exchange.getResponse().getHeaders().set(GatewayConstants.HEADER_TRACE_ID, traceId);
        exchange.getResponse().getHeaders().set(GatewayConstants.HEADER_CORRELATION_ID, correlationId);
        exchange.getResponse().getHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponse().getHeaders().set("X-Frame-Options", "DENY");

        long contentLength = request.getHeaders().getContentLength();
        long maxAllowed = routeAccessPolicy.isUploadPath(normalizedPath)
                ? properties.getTimeouts().getMaxUploadSizeBytes()
                : properties.getTimeouts().getMaxRequestSizeBytes();
        if (contentLength > maxAllowed) {
            return errorWriter.writeError(
                    exchange,
                    ErrorCode.PAYLOAD_TOO_LARGE,
                    "Request payload exceeds maximum allowed size of " + maxAllowed + " bytes"
            );
        }

        // Always sanitize untrusted client-supplied identity and internal secret headers before auth & routing
        ServerHttpRequest mutatedRequest = request.mutate()
                .path(normalizedPath)
                .headers(headers -> {
                    headers.remove(GatewayConstants.HEADER_USER_ID);
                    headers.remove(GatewayConstants.HEADER_USER_ROLE);
                    headers.remove(GatewayConstants.HEADER_USER_ROLES);
                    headers.remove(GatewayConstants.HEADER_USER_EMAIL);
                    headers.remove(GatewayConstants.HEADER_GATEWAY_AUTH);
                    headers.remove(GatewayConstants.HEADER_INTERNAL_SECRET);
                    headers.set(GatewayConstants.HEADER_TRACE_ID, traceId);
                    headers.set(GatewayConstants.HEADER_CORRELATION_ID, correlationId);
                })
                .build();

        return chain.filter(exchange.mutate().request(mutatedRequest).build())
                .contextWrite(ctx -> ctx.put(GatewayConstants.MDC_TRACE_ID, traceId))
                .doOnEach(signal -> {
                    if (signal.isOnNext() || signal.isOnError() || signal.isOnComplete()) {
                        MDC.put(GatewayConstants.MDC_TRACE_ID, traceId);
                    }
                })
                .doFinally(sig -> MDC.remove(GatewayConstants.MDC_TRACE_ID));
    }

    private String sanitizeOrGenerate(String candidate, String fallback) {
        if (candidate != null) {
            String trimmed = candidate.trim();
            if (SAFE_TRACE_PATTERN.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        return (fallback != null && !fallback.isBlank()) ? fallback : UUID.randomUUID().toString();
    }
}
