package com.core.main.shared.constants;

public final class CacheConstants {

    private CacheConstants() {
    }

    public static final String NAMESPACE = "core:";
    public static final String CATEGORIES_KEY = NAMESPACE + "catalog:categories:v1";
    public static final String SERVICE_PREFIX = NAMESPACE + "catalog:service:v1:";
    public static final String PRICING_PREFIX = NAMESPACE + "catalog:pricing:v1:";
    public static final String PROVIDER_PREFIX = NAMESPACE + "provider:v1:";
    public static final String AUTHZ_PREFIX = NAMESPACE + "authz:v1:";

    // Shared Auth revocation namespace in Redis
    public static final String AUTH_TOKEN_BLACKLIST_PREFIX = "auth:token:blacklist:";
}
