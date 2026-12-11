package com.notification.main.shared.constants;

public final class SecurityConstants {

    private SecurityConstants() {
    }

    public static final String HEADER_AUTHORIZATION = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";
    public static final String HEADER_INTERNAL_SECRET = "X-Internal-Service-Secret";
    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String MDC_TRACE_ID = "traceId";

    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    public static final String ROLE_SUPER_ADMIN = "ROLE_SUPER_ADMIN";
    public static final String INTERNAL_SERVICE_AUTHORITY = "INTERNAL_SERVICE";

    public static final String PERMISSION_NOTIFICATION_SEND = "notification:send";
    public static final String PERMISSION_NOTIFICATION_READ = "notification:read";
    public static final String PERMISSION_NOTIFICATION_WRITE = "notification:write";
    public static final String PERMISSION_NOTIFICATION_OPS_READ = "notification:ops:read";
    public static final String PERMISSION_NOTIFICATION_OPS_RETRY = "notification:ops:retry";
    public static final String PERMISSION_TEMPLATE_READ = "notification:template:read";
    public static final String PERMISSION_TEMPLATE_WRITE = "notification:template:write";
    public static final String PERMISSION_PREFERENCE_READ = "notification:preference:read";
    public static final String PERMISSION_PREFERENCE_WRITE = "notification:preference:write";
}
