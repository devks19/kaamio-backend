package com.auth.main.shared.constants;

public final class MessagingConstants {

    private MessagingConstants() {
    }

    public static final String ROUTING_ACCOUNT_REGISTERED = "auth.account.registered";
    public static final String ROUTING_EMAIL_VERIFICATION = "auth.email.verification";
    public static final String ROUTING_PASSWORD_RESET = "auth.password.reset";
    public static final String ROUTING_ACCOUNT_STATUS_CHANGED = "auth.account.status.changed";
    public static final String ROUTING_PERMISSIONS_INVALIDATED = "auth.permissions.invalidated";

    public static final String EVENT_ACCOUNT_REGISTERED = "AccountRegistered";
    public static final String EVENT_EMAIL_VERIFICATION_REQUESTED = "EmailVerificationRequested";
    public static final String EVENT_PASSWORD_RESET_REQUESTED = "PasswordResetRequested";
    public static final String EVENT_ACCOUNT_STATUS_CHANGED = "AccountStatusChanged";
    public static final String EVENT_PERMISSIONS_INVALIDATED = "UserPermissionsInvalidated";
}
