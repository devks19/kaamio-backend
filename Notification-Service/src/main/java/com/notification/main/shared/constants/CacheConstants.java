package com.notification.main.shared.constants;

public final class CacheConstants {

    private CacheConstants() {
    }

    public static final String NAMESPACE = "notification:";
    public static final String TEMPLATE_PREFIX = NAMESPACE + "template:v1:";
    public static final String PREFERENCE_PREFIX = NAMESPACE + "pref:v1:";
    public static final String AUTHZ_PREFIX = NAMESPACE + "authz:v1:";

    // Shared Auth revocation namespace in Redis
    public static final String AUTH_TOKEN_BLACKLIST_PREFIX = "auth:token:blacklist:";
}
