package com.employee.main.shared.constants;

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

    public static final String PERMISSION_EMPLOYEE_READ = "employee:read";
    public static final String PERMISSION_EMPLOYEE_WRITE = "employee:write";
    public static final String PERMISSION_EMPLOYEE_STATUS_WRITE = "employee:status:write";
    public static final String PERMISSION_DEPARTMENT_READ = "department:read";
    public static final String PERMISSION_DEPARTMENT_WRITE = "department:write";
    public static final String PERMISSION_DESIGNATION_READ = "designation:read";
    public static final String PERMISSION_DESIGNATION_WRITE = "designation:write";
    public static final String PERMISSION_DOCUMENT_READ = "employee:document:read";
    public static final String PERMISSION_DOCUMENT_WRITE = "employee:document:write";
    public static final String PERMISSION_DOCUMENT_SENSITIVE_READ = "employee:document:sensitive:read";
}
