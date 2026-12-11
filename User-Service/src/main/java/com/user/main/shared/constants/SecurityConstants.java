package com.user.main.shared.constants;

public final class SecurityConstants {

    private SecurityConstants() {
    }

    public static final String HEADER_AUTHORIZATION = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";
    public static final String HEADER_INTERNAL_SECRET = "X-Internal-Service-Secret";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String MDC_TRACE_ID = "traceId";

    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    public static final String ROLE_SUPER_ADMIN = "ROLE_SUPER_ADMIN";
    public static final String INTERNAL_SERVICE_AUTHORITY = "INTERNAL_SERVICE";

    public static final String PERMISSION_PROFILE_READ = "user:profile:read";
    public static final String PERMISSION_PROFILE_WRITE = "user:profile:write";
}
