package com.gateway.main.infrastructure.observability;

import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ReactiveLoadBalancerClientFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Measures true downstream transport execution latency after load-balancer instance resolution.
 */
@Component
@RequiredArgsConstructor
public class GatewayObservabilityGlobalFilter implements GlobalFilter, Ordered {

    private final GatewayMetrics metrics;

    @Override
    public int getOrder() {
        return ReactiveLoadBalancerClientFilter.LOAD_BALANCER_CLIENT_FILTER_ORDER + 50;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        long downstreamStart = System.nanoTime();
        return chain.filter(exchange).doFinally(sig -> {
            Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
            String routeId = route != null ? route.getId() : "unknown";
            String serviceId = route != null && route.getUri() != null && route.getUri().getHost() != null
                    ? route.getUri().getHost()
                    : "unknown";
            metrics.recordDownstreamLatency(routeId, serviceId, Math.max(0L, System.nanoTime() - downstreamStart));
        });
    }
}
