package com.gateway.main.infrastructure.ratelimit;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.infrastructure.observability.GatewayMetrics;
import com.gateway.main.infrastructure.security.AuthenticatedIdentity;
import com.gateway.main.infrastructure.security.RouteAccessPolicy;
import com.gateway.main.shared.constants.GatewayConstants;
import com.gateway.main.shared.exception.ErrorCode;
import com.gateway.main.shared.response.GatewayErrorResponseWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;

/**
 * Executes rate limiting after authentication so authenticated users are keyed deterministically by userId
 * and unauthenticated clients cannot spoof arbitrary X-Forwarded-For headers when proxies are untrusted.
 */
@Component
@RequiredArgsConstructor
public class RateLimitingWebFilter implements WebFilter, Ordered {

    private final GatewayProperties properties;
    private final RateLimitPolicyResolver policyResolver;
    private final RedisSlidingWindowRateLimiter rateLimiter;
    private final GatewayMetrics metrics;
    private final GatewayErrorResponseWriter errorWriter;

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!properties.getRateLimit().isEnabled()) {
            return chain.filter(exchange);
        }

        ServerHttpRequest request = exchange.getRequest();
        HttpMethod method = request.getMethod();
        String path = RouteAccessPolicy.normalizePath(request.getPath().value());

        if (policyResolver.shouldBypassRateLimit(method, path)) {
            return chain.filter(exchange);
        }

        String policyName = policyResolver.resolvePolicyName(method, path);
        GatewayProperties.RateLimitPolicy policy = properties.getRateLimit().getPolicies()
                .getOrDefault(policyName, GatewayProperties.RateLimitPolicy.of(100, 60, false));

        String clientKey = resolveStableClientKey(exchange, request);

        return rateLimiter.checkLimit(policyName, clientKey, policy)
                .flatMap(decision -> {
                    exchange.getResponse().getHeaders().set(GatewayConstants.HEADER_RATE_LIMIT_POLICY, policyName);
                    exchange.getResponse().getHeaders().set(GatewayConstants.HEADER_RATE_LIMIT_LIMIT, String.valueOf(decision.limit()));
                    exchange.getResponse().getHeaders().set(GatewayConstants.HEADER_RATE_LIMIT_REMAINING, String.valueOf(decision.remaining()));

                    if (decision.failClosedOutage()) {
                        metrics.recordRateLimitRejection(policyName, "REDIS_FAIL_CLOSED");
                        return errorWriter.writeError(
                                exchange,
                                ErrorCode.SERVICE_UNAVAILABLE,
                                "Rate limiter temporarily unavailable for security-sensitive endpoint"
                        );
                    }

                    if (!decision.allowed()) {
                        exchange.getResponse().getHeaders().set(GatewayConstants.HEADER_RETRY_AFTER, String.valueOf(decision.resetAfterSeconds()));
                        metrics.recordRateLimitRejection(policyName, "QUOTA_EXCEEDED");
                        return errorWriter.writeError(
                                exchange,
                                ErrorCode.RATE_LIMIT_EXCEEDED,
                                "Rate limit exceeded for policy " + policyName + ". Retry after " + decision.resetAfterSeconds() + "s"
                        );
                    }

                    return chain.filter(exchange);
                });
    }

    private String resolveStableClientKey(ServerWebExchange exchange, ServerHttpRequest request) {
        AuthenticatedIdentity identity = exchange.getAttribute(GatewayConstants.ATTR_AUTHENTICATED_IDENTITY);
        if (identity != null && identity.userId() != null) {
            return "usr:" + identity.userId();
        }

        String remoteHost = extractRemoteIp(request);
        if (properties.getSecurity().isTrustForwardedIp() && isTrustedProxy(remoteHost)) {
            String forwardedFor = request.getHeaders().getFirst("X-Forwarded-For");
            if (forwardedFor != null && !forwardedFor.isBlank()) {
                int commaIdx = forwardedFor.indexOf(',');
                String clientIp = (commaIdx > 0 ? forwardedFor.substring(0, commaIdx) : forwardedFor).trim();
                if (!clientIp.isEmpty() && clientIp.length() <= 64) {
                    return "ip:" + clientIp;
                }
            }
        }
        return "ip:" + remoteHost;
    }

    private String extractRemoteIp(ServerHttpRequest request) {
        InetSocketAddress addr = request.getRemoteAddress();
        if (addr == null) {
            return "unknown-peer";
        }
        InetAddress inet = addr.getAddress();
        return inet != null ? inet.getHostAddress() : addr.getHostString();
    }

    private boolean isTrustedProxy(String remoteIp) {
        List<String> trusted = properties.getSecurity().getTrustedProxyCidrs();
        return trusted != null && trusted.contains(remoteIp);
    }
}
