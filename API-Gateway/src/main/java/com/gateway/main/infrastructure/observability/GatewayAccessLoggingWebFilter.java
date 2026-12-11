package com.gateway.main.infrastructure.observability;

import com.gateway.main.shared.constants.GatewayConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Records gateway-level request metrics and sanitized structured access logs without ever
 * printing Authorization headers, query parameters, JWTs, secrets, or request bodies.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatewayAccessLoggingWebFilter implements WebFilter, Ordered {

    private final GatewayMetrics metrics;

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return chain.filter(exchange).doFinally(signalType -> {
            Long startObj = exchange.getAttribute(GatewayConstants.ATTR_START_NANOS);
            long durationNanos = startObj != null ? Math.max(0L, System.nanoTime() - startObj) : 0L;

            HttpStatusCode statusCode = exchange.getResponse().getStatusCode();
            int status = statusCode != null ? statusCode.value() : 200;

            Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
            String routeId = route != null ? route.getId() : "gateway-local";
            String serviceId = route != null && route.getUri() != null && route.getUri().getHost() != null
                    ? route.getUri().getHost()
                    : "API-Gateway";

            String method = exchange.getRequest().getMethod() != null
                    ? exchange.getRequest().getMethod().name()
                    : "UNKNOWN";
            String traceId = String.valueOf(exchange.getAttributes().getOrDefault(GatewayConstants.ATTR_TRACE_ID, "unavailable"));
            String path = String.valueOf(exchange.getAttributes().getOrDefault(
                    GatewayConstants.ATTR_ORIGINAL_PATH,
                    exchange.getRequest().getURI().getRawPath()
            ));

            metrics.recordRequest(routeId, serviceId, method, status, durationNanos);
            if (status >= 500 && !routeId.equals("gateway-local")) {
                metrics.recordRoutingFailure(serviceId, "HTTP_" + status);
            }

            if (log.isDebugEnabled() || status >= 400) {
                log.info("gateway_request traceId={} method={} path={} route={} service={} status={} durationMs={}",
                        traceId, method, path, routeId, serviceId, status, durationNanos / 1_000_000L);
            }
        });
    }
}
