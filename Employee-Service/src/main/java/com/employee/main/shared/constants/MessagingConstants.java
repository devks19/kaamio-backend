package com.employee.main.shared.constants;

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

    // Outbound Employee events
    public static final String ROUTING_EMPLOYEE_CREATED = "employee.created";
    public static final String ROUTING_EMPLOYEE_UPDATED = "employee.updated";
    public static final String ROUTING_EMPLOYEE_ACTIVATED = "employee.activated";
    public static final String ROUTING_EMPLOYEE_DEACTIVATED = "employee.deactivated";
    public static final String ROUTING_EMPLOYEE_DELETED = "employee.deleted";

    public static final String EVENT_EMPLOYEE_CREATED = "EmployeeCreated";
    public static final String EVENT_EMPLOYEE_UPDATED = "EmployeeUpdated";
    public static final String EVENT_EMPLOYEE_ACTIVATED = "EmployeeActivated";
    public static final String EVENT_EMPLOYEE_DEACTIVATED = "EmployeeDeactivated";
    public static final String EVENT_EMPLOYEE_DELETED = "EmployeeDeleted";
}
