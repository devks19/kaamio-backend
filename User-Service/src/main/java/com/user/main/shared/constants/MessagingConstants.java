package com.user.main.shared.constants;

public final class MessagingConstants {

    private MessagingConstants() {
    }

    // Inbound Auth Service routing keys & event types
    public static final String ROUTING_ACCOUNT_REGISTERED = "auth.account.registered";
    public static final String ROUTING_ACCOUNT_STATUS_CHANGED = "auth.account.status.changed";
    public static final String ROUTING_ACCOUNT_DELETED = "auth.account.deleted";
    public static final String ROUTING_PERMISSIONS_INVALIDATED = "auth.permissions.invalidated";

    public static final String EVENT_ACCOUNT_REGISTERED = "AccountRegistered";
    public static final String EVENT_ACCOUNT_CREATED = "AccountCreated";
    public static final String EVENT_ACCOUNT_STATUS_CHANGED = "AccountStatusChanged";
    public static final String EVENT_ACCOUNT_ACTIVATED = "AccountActivated";
    public static final String EVENT_ACCOUNT_SUSPENDED = "AccountSuspended";
    public static final String EVENT_ACCOUNT_DEACTIVATED = "AccountDeactivated";
    public static final String EVENT_ACCOUNT_DELETED = "AccountDeleted";
    public static final String EVENT_PERMISSIONS_INVALIDATED = "UserPermissionsInvalidated";

    // Outbound User Service routing keys & event types
    public static final String ROUTING_USER_PROFILE_CREATED = "user.profile.created";
    public static final String ROUTING_USER_PROFILE_UPDATED = "user.profile.updated";
    public static final String ROUTING_USER_PROFILE_DEACTIVATED = "user.profile.deactivated";
    public static final String ROUTING_USER_PROFILE_ACTIVATED = "user.profile.activated";

    public static final String EVENT_USER_PROFILE_CREATED = "UserProfileCreated";
    public static final String EVENT_USER_PROFILE_UPDATED = "UserProfileUpdated";
    public static final String EVENT_USER_PROFILE_DEACTIVATED = "UserProfileDeactivated";
    public static final String EVENT_USER_PROFILE_ACTIVATED = "UserProfileActivated";
}
