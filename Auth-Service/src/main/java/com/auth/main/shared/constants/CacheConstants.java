package com.auth.main.shared.constants;

public final class CacheConstants {

    private CacheConstants() {
    }

    public static final String NAMESPACE = "auth:";
    public static final String USER_PERMS_PREFIX = NAMESPACE + "user:perms:v1:";
    public static final String TOKEN_BLACKLIST_PREFIX = NAMESPACE + "token:blacklist:";
    public static final String RATE_LIMIT_PREFIX = NAMESPACE + "ratelimit:";
    public static final String ACCOUNT_STATUS_PREFIX = NAMESPACE + "account:status:v1:";
}
