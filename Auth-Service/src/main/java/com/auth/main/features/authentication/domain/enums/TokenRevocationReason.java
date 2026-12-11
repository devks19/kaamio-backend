package com.auth.main.features.authentication.domain.enums;

public enum TokenRevocationReason {
    ROTATED,
    LOGOUT,
    LOGOUT_ALL,
    PASSWORD_CHANGED,
    PASSWORD_RESET,
    ACCOUNT_SUSPENDED,
    ACCOUNT_DEACTIVATED,
    TOKEN_REUSE_DETECTED,
    ADMIN_REVOKED
}
