package com.customer.main.shared.constants;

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

    public static final String PERMISSION_CUSTOMER_READ = "customer:read";
    public static final String PERMISSION_CUSTOMER_WRITE = "customer:write";
    public static final String PERMISSION_CUSTOMER_STATUS_WRITE = "customer:status:write";
    public static final String PERMISSION_CUSTOMER_LINK_WRITE = "customer:link:write";
    public static final String PERMISSION_CUSTOMER_ADDRESS_READ = "customer:address:read";
    public static final String PERMISSION_CUSTOMER_ADDRESS_WRITE = "customer:address:write";
}
