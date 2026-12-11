package com.employee.main.shared.constants;

public final class CacheConstants {

    private CacheConstants() {
    }

    public static final String NAMESPACE = "employee:";
    public static final String SUMMARY_PREFIX = NAMESPACE + "summary:v1:";
    public static final String DEPARTMENTS_KEY = NAMESPACE + "catalog:departments:v1";
    public static final String DESIGNATIONS_KEY = NAMESPACE + "catalog:designations:v1";
    public static final String AUTHZ_PREFIX = NAMESPACE + "authz:v1:";

    // Shared Auth revocation namespace in Redis
    public static final String AUTH_TOKEN_BLACKLIST_PREFIX = "auth:token:blacklist:";
}
