package com.gateway.main.infrastructure.routing;

import com.gateway.main.infrastructure.config.GatewayProperties;
import com.gateway.main.infrastructure.resilience.ResilienceConfig;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.GatewayFilterSpec;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.Set;

/**
 * Authoritative Eureka-backed routing table covering all 6 Kaamio microservices without shadowing,
 * enforcing GET-only bounded retries and isolated per-service circuit breakers.
 */
@Configuration
public class GatewayRoutesConfig {

    private static final Set<String> GATEWAY_ERROR_STATUS_CODES = Set.of("502", "503", "504");

    @Bean
    public RouteLocator kaamioRouteLocator(RouteLocatorBuilder builder, GatewayProperties properties) {
        int getRetries = Math.max(properties.getResilience().getIdempotentGetRetries(), 0);
        long standardResponseMs = properties.getTimeouts().getResponseTimeout().toMillis();
        long uploadResponseMs = properties.getTimeouts().getUploadResponseTimeout().toMillis();
        int connectMs = properties.getTimeouts().getConnectTimeoutMs();

        return builder.routes()
                // 1. Auth Service: /api/v1/auth/**, /api/v1/accounts/**, /api/v1/rbac/**
                .route("auth-service-route", r -> r
                        .order(10)
                        .path("/api/v1/auth/**", "/api/v1/accounts/**", "/api/v1/rbac/**")
                        .filters(f -> f
                                .circuitBreaker(c -> c
                                        .setName(ResilienceConfig.CB_AUTH)
                                        .setFallbackUri("forward:/__gateway/fallback/Auth-Service")
                                        .setStatusCodes(GATEWAY_ERROR_STATUS_CODES)))
                        .metadata("response-timeout", standardResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://Auth-Service"))

                // 2. User Service: /api/v1/users/**
                .route("user-service-route", r -> r
                        .order(20)
                        .path("/api/v1/users/**")
                        .filters(f -> applyIdempotentGetRetryAndCb(
                                f, ResilienceConfig.CB_USER, "User-Service", getRetries))
                        .metadata("response-timeout", standardResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://User-Service"))

                // 3. Employee Document & Upload URL workflows (extended timeout, zero retries)
                .route("employee-documents-route", r -> r
                        .order(25)
                        .path("/api/v1/employees/*/documents", "/api/v1/employees/*/documents/**")
                        .filters(f -> f
                                .circuitBreaker(c -> c
                                        .setName(ResilienceConfig.CB_EMPLOYEE_DOCUMENTS)
                                        .setFallbackUri("forward:/__gateway/fallback/Employee-Service")
                                        .setStatusCodes(GATEWAY_ERROR_STATUS_CODES)))
                        .metadata("response-timeout", uploadResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://Employee-Service"))

                // 4. Employee & Org Structure: /api/v1/employees/**, /api/v1/departments/**, /api/v1/designations/**
                .route("employee-service-route", r -> r
                        .order(30)
                        .path("/api/v1/employees/**", "/api/v1/departments/**", "/api/v1/designations/**")
                        .filters(f -> applyIdempotentGetRetryAndCb(
                                f, ResilienceConfig.CB_EMPLOYEE, "Employee-Service", getRetries))
                        .metadata("response-timeout", standardResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://Employee-Service"))

                // 5. Customer Service: /api/v1/customers/**
                .route("customer-service-route", r -> r
                        .order(40)
                        .path("/api/v1/customers/**")
                        .filters(f -> applyIdempotentGetRetryAndCb(
                                f, ResilienceConfig.CB_CUSTOMER, "Customer-Service", getRetries))
                        .metadata("response-timeout", standardResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://Customer-Service"))

                // 6a. Core Service canonical namespace prefix: /api/v1/core/** -> /api/v1/**
                .route("core-service-prefixed-route", r -> r
                        .order(50)
                        .path("/api/v1/core/**")
                        .filters(f -> {
                            f.rewritePath("/api/v1/core(?<segment>/?.*)", "/api/v1${segment}");
                            return applyIdempotentGetRetryAndCb(
                                    f, ResilienceConfig.CB_CORE, "Core-Service", getRetries);
                        })
                        .metadata("response-timeout", standardResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://Core-Service"))

                // 6b. Core Service direct domain prefixes
                .route("core-service-direct-route", r -> r
                        .order(55)
                        .path(
                                "/api/v1/service-categories", "/api/v1/service-categories/**",
                                "/api/v1/services", "/api/v1/services/**",
                                "/api/v1/service-requests", "/api/v1/service-requests/**",
                                "/api/v1/bookings", "/api/v1/bookings/**",
                                "/api/v1/orders", "/api/v1/orders/**",
                                "/api/v1/providers", "/api/v1/providers/**",
                                "/api/v1/payments", "/api/v1/payments/**"
                        )
                        .filters(f -> applyIdempotentGetRetryAndCb(
                                f, ResilienceConfig.CB_CORE, "Core-Service", getRetries))
                        .metadata("response-timeout", standardResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://Core-Service"))

                // 7. Notification Service: /api/v1/notifications/**, /api/v1/notification-preferences/**, /api/v1/templates/**
                .route("notification-service-route", r -> r
                        .order(60)
                        .path(
                                "/api/v1/notifications", "/api/v1/notifications/**",
                                "/api/v1/notification-preferences", "/api/v1/notification-preferences/**",
                                "/api/v1/templates", "/api/v1/templates/**"
                        )
                        .filters(f -> applyIdempotentGetRetryAndCb(
                                f, ResilienceConfig.CB_NOTIFICATION, "Notification-Service", getRetries))
                        .metadata("response-timeout", standardResponseMs)
                        .metadata("connect-timeout", connectMs)
                        .uri("lb://Notification-Service"))
                .build();
    }

    private GatewayFilterSpec applyIdempotentGetRetryAndCb(
            GatewayFilterSpec spec,
            String circuitBreakerName,
            String serviceName,
            int getRetries
    ) {
        spec.circuitBreaker(c -> c
                .setName(circuitBreakerName)
                .setFallbackUri("forward:/__gateway/fallback/" + serviceName)
                .setStatusCodes(GATEWAY_ERROR_STATUS_CODES));

        if (getRetries > 0) {
            spec.retry(retryConfig -> retryConfig
                    .setRetries(getRetries)
                    .setMethods(HttpMethod.GET)
                    .setStatuses(HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT)
                    .setBackoff(Duration.ofMillis(50), Duration.ofMillis(250), 2, false));
        }
        return spec;
    }
}
