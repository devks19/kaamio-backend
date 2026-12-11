package com.core.main.shared.constants;

public final class SecurityConstants {

    private SecurityConstants() {
    }

    public static final String HEADER_AUTHORIZATION = "Authorization";
    public static final String BEARER_PREFIX = "Bearer ";
    public static final String HEADER_INTERNAL_SECRET = "X-Internal-Service-Secret";
    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String HEADER_WEBHOOK_SIGNATURE = "X-Webhook-Signature";
    public static final String HEADER_TRACE_ID = "X-Trace-Id";
    public static final String MDC_TRACE_ID = "traceId";

    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    public static final String ROLE_SUPER_ADMIN = "ROLE_SUPER_ADMIN";
    public static final String INTERNAL_SERVICE_AUTHORITY = "INTERNAL_SERVICE";

    public static final String PERMISSION_SERVICE_WRITE = "core:service:write";
    public static final String PERMISSION_PRICING_WRITE = "core:pricing:write";
    public static final String PERMISSION_BOOKING_READ = "core:booking:read";
    public static final String PERMISSION_BOOKING_WRITE = "core:booking:write";
    public static final String PERMISSION_ORDER_READ = "core:order:read";
    public static final String PERMISSION_ORDER_ASSIGN = "core:order:assign";
    public static final String PERMISSION_ORDER_TRANSITION = "core:order:transition";
    public static final String PERMISSION_PROVIDER_WRITE = "core:provider:write";
    public static final String PERMISSION_PAYMENT_READ = "core:payment:read";
    public static final String PERMISSION_PAYMENT_WRITE = "core:payment:write";
    public static final String PERMISSION_PAYMENT_REFUND = "core:payment:refund";
}
