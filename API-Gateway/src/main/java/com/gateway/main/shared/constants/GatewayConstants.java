package com.gateway.main.shared.constants;

public final class GatewayConstants {

    private GatewayConstants() {
    }

    public static final String HEADER_AUTHORIZATION = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";

    // Trusted gateway-propagated identity and tracing headers
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_ROLE = "X-User-Role";
    public static final String HEADER_USER_ROLES = "X-User-Roles";
    public static final String HEADER_USER_EMAIL = "X-User-Email";
    public static final String HEADER_GATEWAY_AUTH = "X-Gateway-Authenticated";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";

    // Internal service secret must NEVER be accepted from external clients
    public static final String HEADER_INTERNAL_SECRET = "X-Internal-Service-Secret";

    // Rate limit response headers
    public static final String HEADER_RATE_LIMIT_LIMIT = "X-RateLimit-Limit";
    public static final String HEADER_RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";
    public static final String HEADER_RETRY_AFTER = "Retry-After";
    public static final String HEADER_RATE_LIMIT_POLICY = "X-RateLimit-Policy";

    public static final String MDC_TRACE_ID = "traceId";

    // ServerWebExchange attributes
    public static final String ATTR_TRACE_ID = "kaamio.gateway.traceId";
    public static final String ATTR_CORRELATION_ID = "kaamio.gateway.correlationId";
    public static final String ATTR_AUTHENTICATED_IDENTITY = "kaamio.gateway.identity";
    public static final String ATTR_ORIGINAL_PATH = "kaamio.gateway.originalPath";
    public static final String ATTR_START_NANOS = "kaamio.gateway.startNanos";

    // Shared Auth Redis revocation key prefix
    public static final String AUTH_TOKEN_BLACKLIST_PREFIX = "auth:token:blacklist:";

    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    public static final String ROLE_SUPER_ADMIN = "ROLE_SUPER_ADMIN";
}
