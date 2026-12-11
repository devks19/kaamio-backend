package com.notification.main.shared.constants;

public final class MessagingConstants {

    private MessagingConstants() {
    }

    // Auth Service Events
    public static final String ROUTING_AUTH_ACCOUNT_REGISTERED = "auth.account.registered";
    public static final String ROUTING_AUTH_EMAIL_VERIFICATION = "auth.email.verification";
    public static final String ROUTING_AUTH_PASSWORD_RESET = "auth.password.reset";
    public static final String ROUTING_AUTH_ACCOUNT_STATUS_CHANGED = "auth.account.status.changed";
    public static final String ROUTING_AUTH_PERMISSIONS_INVALIDATED = "auth.permissions.invalidated";

    public static final String EVENT_ACCOUNT_REGISTERED = "AccountRegistered";
    public static final String EVENT_EMAIL_VERIFICATION_REQUESTED = "EmailVerificationRequested";
    public static final String EVENT_PASSWORD_RESET_REQUESTED = "PasswordResetRequested";
    public static final String EVENT_ACCOUNT_STATUS_CHANGED = "AccountStatusChanged";
    public static final String EVENT_PERMISSIONS_INVALIDATED = "UserPermissionsInvalidated";

    // User Service Events
    public static final String ROUTING_USER_PROFILE_CREATED = "user.profile.created";
    public static final String ROUTING_USER_PROFILE_UPDATED = "user.profile.updated";
    public static final String ROUTING_USER_PROFILE_ACTIVATED = "user.profile.activated";
    public static final String ROUTING_USER_PROFILE_DEACTIVATED = "user.profile.deactivated";

    public static final String EVENT_USER_PROFILE_CREATED = "UserProfileCreated";
    public static final String EVENT_USER_PROFILE_UPDATED = "UserProfileUpdated";
    public static final String EVENT_USER_PROFILE_ACTIVATED = "UserProfileActivated";
    public static final String EVENT_USER_PROFILE_DEACTIVATED = "UserProfileDeactivated";

    // Employee Service Events
    public static final String ROUTING_EMPLOYEE_CREATED = "employee.created";
    public static final String ROUTING_EMPLOYEE_ACTIVATED = "employee.activated";
    public static final String ROUTING_EMPLOYEE_DEACTIVATED = "employee.deactivated";
    public static final String ROUTING_EMPLOYEE_DELETED = "employee.deleted";

    public static final String EVENT_EMPLOYEE_CREATED = "EmployeeCreated";
    public static final String EVENT_EMPLOYEE_ACTIVATED = "EmployeeActivated";
    public static final String EVENT_EMPLOYEE_DEACTIVATED = "EmployeeDeactivated";
    public static final String EVENT_EMPLOYEE_DELETED = "EmployeeDeleted";

    // Customer Service Events
    public static final String ROUTING_CUSTOMER_CREATED = "customer.created";
    public static final String ROUTING_CUSTOMER_ACTIVATED = "customer.activated";
    public static final String ROUTING_CUSTOMER_SUSPENDED = "customer.suspended";
    public static final String ROUTING_CUSTOMER_DEACTIVATED = "customer.deactivated";

    public static final String EVENT_CUSTOMER_CREATED = "CustomerCreated";
    public static final String EVENT_CUSTOMER_ACTIVATED = "CustomerActivated";
    public static final String EVENT_CUSTOMER_SUSPENDED = "CustomerSuspended";
    public static final String EVENT_CUSTOMER_DEACTIVATED = "CustomerDeactivated";

    // Core Service Events
    public static final String ROUTING_CORE_SERVICE_REQUEST_CREATED = "core.service-request.created";
    public static final String ROUTING_CORE_BOOKING_CREATED = "core.booking.created";
    public static final String ROUTING_CORE_BOOKING_CONFIRMED = "core.booking.confirmed";
    public static final String ROUTING_CORE_BOOKING_CANCELLED = "core.booking.cancelled";
    public static final String ROUTING_CORE_ORDER_ASSIGNED = "core.order.assigned";
    public static final String ROUTING_CORE_ORDER_STATUS_CHANGED = "core.order.status.changed";
    public static final String ROUTING_CORE_PAYMENT_INITIATED = "core.payment.initiated";
    public static final String ROUTING_CORE_PAYMENT_SUCCEEDED = "core.payment.succeeded";
    public static final String ROUTING_CORE_PAYMENT_FAILED = "core.payment.failed";
    public static final String ROUTING_CORE_REFUND_COMPLETED = "core.payment.refunded";

    public static final String EVENT_SERVICE_REQUEST_CREATED = "ServiceRequestCreated";
    public static final String EVENT_BOOKING_CREATED = "BookingCreated";
    public static final String EVENT_BOOKING_CONFIRMED = "BookingConfirmed";
    public static final String EVENT_BOOKING_CANCELLED = "BookingCancelled";
    public static final String EVENT_ORDER_ASSIGNED = "OrderAssigned";
    public static final String EVENT_ORDER_STATUS_CHANGED = "OrderStatusChanged";
    public static final String EVENT_PAYMENT_INITIATED = "PaymentInitiated";
    public static final String EVENT_PAYMENT_SUCCEEDED = "PaymentSucceeded";
    public static final String EVENT_PAYMENT_FAILED = "PaymentFailed";
    public static final String EVENT_REFUND_COMPLETED = "RefundCompleted";
}
