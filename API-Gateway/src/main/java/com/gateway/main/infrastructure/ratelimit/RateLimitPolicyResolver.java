package com.gateway.main.infrastructure.ratelimit;

import com.gateway.main.infrastructure.security.RouteAccessPolicy;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import java.util.Set;

/**
 * Maps endpoints into distinct rate-limit policy tiers rather than applying one uniform quota.
 */
@Component
public class RateLimitPolicyResolver {

    public static final String POLICY_PASSWORD_RECOVERY = "PASSWORD_RECOVERY";
    public static final String POLICY_AUTH = "AUTH";
    public static final String POLICY_WEBHOOK = "WEBHOOK";
    public static final String POLICY_DISCOVERY = "DISCOVERY";
    public static final String POLICY_CUSTOMER = "CUSTOMER";
    public static final String POLICY_ADMIN = "ADMIN";
    public static final String POLICY_GENERAL = "GENERAL";

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private static final Set<String> PASSWORD_RECOVERY_PATHS = Set.of(
            "/api/v1/auth/password/forgot",
            "/api/v1/auth/password/reset",
            "/api/v1/auth/resend-verification",
            "/api/v1/auth/verify-email"
    );

    private final RouteAccessPolicy routeAccessPolicy;

    public RateLimitPolicyResolver(RouteAccessPolicy routeAccessPolicy) {
        this.routeAccessPolicy = routeAccessPolicy;
    }

    public boolean shouldBypassRateLimit(HttpMethod method, String normalizedPath) {
        if (HttpMethod.OPTIONS.equals(method)) {
            return true;
        }
        return MATCHER.match("/actuator/**", normalizedPath)
                || normalizedPath.equals("/v3/api-docs")
                || MATCHER.match("/v3/api-docs/**", normalizedPath);
    }

    public String resolvePolicyName(HttpMethod method, String normalizedPath) {
        if (PASSWORD_RECOVERY_PATHS.contains(normalizedPath)) {
            return POLICY_PASSWORD_RECOVERY;
        }
        if (normalizedPath.startsWith("/api/v1/auth/") || normalizedPath.equals("/api/v1/auth")) {
            return POLICY_AUTH;
        }
        if (MATCHER.match("/api/v1/payments/webhooks/**", normalizedPath)
                || MATCHER.match("/api/v1/core/payments/webhooks/**", normalizedPath)) {
            return POLICY_WEBHOOK;
        }
        if (routeAccessPolicy.requiresAdminRole(method, normalizedPath)
                || normalizedPath.startsWith("/api/v1/rbac")
                || normalizedPath.startsWith("/api/v1/accounts")
                || normalizedPath.startsWith("/api/v1/templates")) {
            return POLICY_ADMIN;
        }
        if (HttpMethod.GET.equals(method) && (
                MATCHER.match("/api/v1/services/**", normalizedPath)
                        || normalizedPath.equals("/api/v1/services")
                        || MATCHER.match("/api/v1/service-categories/**", normalizedPath)
                        || normalizedPath.equals("/api/v1/service-categories")
                        || MATCHER.match("/api/v1/core/services/**", normalizedPath)
                        || MATCHER.match("/api/v1/core/service-categories/**", normalizedPath)
                        || normalizedPath.equals("/api/v1/providers/discover")
                        || normalizedPath.equals("/api/v1/core/providers/discover"))) {
            return POLICY_DISCOVERY;
        }
        if (normalizedPath.startsWith("/api/v1/customers")
                || normalizedPath.startsWith("/api/v1/bookings")
                || normalizedPath.startsWith("/api/v1/service-requests")
                || normalizedPath.startsWith("/api/v1/orders")
                || normalizedPath.startsWith("/api/v1/payments")
                || normalizedPath.startsWith("/api/v1/core/")) {
            return POLICY_CUSTOMER;
        }
        return POLICY_GENERAL;
    }
}
