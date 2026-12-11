package com.customer.main.shared.constants;

public final class MessagingConstants {

    private MessagingConstants() {
    }

    // Inbound Auth & User events
    public static final String ROUTING_AUTH_ACCOUNT_STATUS_CHANGED = "auth.account.status.changed";
    public static final String ROUTING_AUTH_ACCOUNT_DELETED = "auth.account.deleted";
    public static final String ROUTING_AUTH_PERMISSIONS_INVALIDATED = "auth.permissions.invalidated";
    public static final String ROUTING_USER_PROFILE_UPDATED = "user.profile.updated";
    public static final String ROUTING_USER_PROFILE_DEACTIVATED = "user.profile.deactivated";

    public static final String EVENT_ACCOUNT_STATUS_CHANGED = "AccountStatusChanged";
    public static final String EVENT_ACCOUNT_ACTIVATED = "AccountActivated";
    public static final String EVENT_ACCOUNT_SUSPENDED = "AccountSuspended";
    public static final String EVENT_ACCOUNT_DEACTIVATED = "AccountDeactivated";
    public static final String EVENT_ACCOUNT_DELETED = "AccountDeleted";
    public static final String EVENT_PERMISSIONS_INVALIDATED = "UserPermissionsInvalidated";
    public static final String EVENT_USER_PROFILE_UPDATED = "UserProfileUpdated";
    public static final String EVENT_USER_PROFILE_DEACTIVATED = "UserProfileDeactivated";

    // Outbound Customer events
    public static final String ROUTING_CUSTOMER_CREATED = "customer.created";
    public static final String ROUTING_CUSTOMER_UPDATED = "customer.updated";
    public static final String ROUTING_CUSTOMER_ACTIVATED = "customer.activated";
    public static final String ROUTING_CUSTOMER_SUSPENDED = "customer.suspended";
    public static final String ROUTING_CUSTOMER_DEACTIVATED = "customer.deactivated";
    public static final String ROUTING_CUSTOMER_ADDRESS_UPDATED = "customer.address.updated";
    public static final String ROUTING_CUSTOMER_ACCOUNT_LINKED = "customer.account.linked";
    public static final String ROUTING_CUSTOMER_ACCOUNT_UNLINKED = "customer.account.unlinked";

    public static final String EVENT_CUSTOMER_CREATED = "CustomerCreated";
    public static final String EVENT_CUSTOMER_UPDATED = "CustomerUpdated";
    public static final String EVENT_CUSTOMER_ACTIVATED = "CustomerActivated";
    public static final String EVENT_CUSTOMER_SUSPENDED = "CustomerSuspended";
    public static final String EVENT_CUSTOMER_DEACTIVATED = "CustomerDeactivated";
    public static final String EVENT_CUSTOMER_ADDRESS_UPDATED = "CustomerAddressUpdated";
    public static final String EVENT_CUSTOMER_ACCOUNT_LINKED = "CustomerAccountLinked";
    public static final String EVENT_CUSTOMER_ACCOUNT_UNLINKED = "CustomerAccountUnlinked";
}
