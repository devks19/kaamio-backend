package com.gateway.main.infrastructure.security;

import com.gateway.main.infrastructure.config.GatewayProperties;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import java.util.List;
import java.util.Set;

/**
 * Centralizes public allowlists, internal operational path isolation, and coarse gateway role enforcement.
 */
@Component
public class RouteAccessPolicy {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private static final Set<String> PUBLIC_AUTH_POST_PATHS = Set.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/verify-email",
            "/api/v1/auth/resend-verification",
            "/api/v1/auth/password/forgot",
            "/api/v1/auth/password/reset"
    );

    private static final List<String> BLOCKED_PATH_PATTERNS = List.of(
            "/internal/**",
            "/*/internal/**",
            "/api/**/internal/**",
            "/api/**/actuator/**",
            "/api/**/v3/api-docs/**",
            "/api/**/swagger-ui/**",
            "/eureka/**",
            "/actuator/gateway/**",
            "/actuator/env/**",
            "/actuator/beans/**",
            "/actuator/configprops/**",
            "/actuator/mappings/**",
            "/actuator/caches/**",
            "/actuator/heapdump",
            "/actuator/threaddump"
    );

    private static final List<String> PUBLIC_GET_PATTERNS = List.of(
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/info",
            "/actuator/prometheus"
    );

    private static final List<String> ADMIN_ONLY_ANY_METHOD_PATTERNS = List.of(
            "/actuator/metrics",
            "/actuator/metrics/**",
            "/api/v1/rbac/roles",
            "/api/v1/rbac/roles/**",
            "/api/v1/rbac/permissions",
            "/api/v1/rbac/permissions/**",
            "/api/v1/notifications/failed",
            "/api/v1/notifications/process-due",
            "/api/v1/notifications/*/retry",
            "/api/v1/bookings/expire-overdue",
            "/api/v1/core/bookings/expire-overdue"
    );

    private static final List<String> ADMIN_ONLY_POST_PATTERNS = List.of(
            "/api/v1/accounts/*/activate",
            "/api/v1/accounts/*/suspend",
            "/api/v1/users/*/activate",
            "/api/v1/users/*/deactivate"
    );

    private final GatewayProperties properties;

    public RouteAccessPolicy(GatewayProperties properties) {
        this.properties = properties;
    }

    public static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        String collapsed = rawPath.replaceAll("/{2,}", "/");
        if (collapsed.length() > 1 && collapsed.endsWith("/")) {
            return collapsed.substring(0, collapsed.length() - 1);
        }
        return collapsed;
    }

    public boolean isBlockedInternalPath(String normalizedPath) {
        for (String pattern : BLOCKED_PATH_PATTERNS) {
            if (MATCHER.match(pattern, normalizedPath)) {
                return true;
            }
        }
        return false;
    }

    public boolean isPublicEndpoint(HttpMethod method, String normalizedPath) {
        if (HttpMethod.OPTIONS.equals(method)) {
            return true;
        }
        if (HttpMethod.GET.equals(method)) {
            for (String pattern : PUBLIC_GET_PATTERNS) {
                if (MATCHER.match(pattern, normalizedPath)) {
                    return true;
                }
            }
            if (properties.getOpenapi().isEnabled()
                    && (normalizedPath.equals("/v3/api-docs")
                    || MATCHER.match("/v3/api-docs/**", normalizedPath)
                    || normalizedPath.equals("/swagger-ui.html")
                    || normalizedPath.equals("/swagger-ui")
                    || MATCHER.match("/swagger-ui/**", normalizedPath))) {
                return true;
            }
            return false;
        }
        if (HttpMethod.POST.equals(method)) {
            if (PUBLIC_AUTH_POST_PATHS.contains(normalizedPath)) {
                return true;
            }
            return MATCHER.match("/api/v1/payments/webhooks/**", normalizedPath)
                    || MATCHER.match("/api/v1/core/payments/webhooks/**", normalizedPath);
        }
        return false;
    }

    public boolean requiresAdminRole(HttpMethod method, String normalizedPath) {
        for (String pattern : ADMIN_ONLY_ANY_METHOD_PATTERNS) {
            if (MATCHER.match(pattern, normalizedPath)) {
                return true;
            }
        }
        if ((HttpMethod.PUT.equals(method) || HttpMethod.POST.equals(method) || HttpMethod.DELETE.equals(method))
                && MATCHER.match("/api/v1/rbac/users/*/roles/**", normalizedPath)) {
            return true;
        }
        if (HttpMethod.POST.equals(method)) {
            for (String pattern : ADMIN_ONLY_POST_PATTERNS) {
                if (MATCHER.match(pattern, normalizedPath)) {
                    return true;
                }
            }
        }
        if ((HttpMethod.POST.equals(method) || HttpMethod.PUT.equals(method) || HttpMethod.PATCH.equals(method))
                && (normalizedPath.equals("/api/v1/templates") || MATCHER.match("/api/v1/templates/**", normalizedPath))) {
            return true;
        }
        return false;
    }

    public boolean isUploadPath(String normalizedPath) {
        return MATCHER.match("/api/v1/employees/*/documents/**", normalizedPath);
    }
}
