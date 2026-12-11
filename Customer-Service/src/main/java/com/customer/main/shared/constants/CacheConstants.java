package com.customer.main.shared.constants;

public final class CacheConstants {

    private CacheConstants() {
    }

    public static final String NAMESPACE = "customer:";
    public static final String SUMMARY_PREFIX = NAMESPACE + "summary:v1:";
    public static final String ADDRESSES_PREFIX = NAMESPACE + "addresses:v1:";
    public static final String AUTHZ_PREFIX = NAMESPACE + "authz:v1:";

    // Shared Auth revocation namespace in Redis
    public static final String AUTH_TOKEN_BLACKLIST_PREFIX = "auth:token:blacklist:";
}
