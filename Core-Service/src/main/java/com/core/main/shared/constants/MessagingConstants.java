package com.core.main.shared.constants;

public final class MessagingConstants {

    private MessagingConstants() {
    }

    // Inbound Auth, Employee & Customer events
    public static final String ROUTING_AUTH_ACCOUNT_STATUS_CHANGED = "auth.account.status.changed";
    public static final String ROUTING_AUTH_ACCOUNT_DELETED = "auth.account.deleted";
    public static final String ROUTING_AUTH_PERMISSIONS_INVALIDATED = "auth.permissions.invalidated";
    public static final String ROUTING_EMPLOYEE_CREATED = "employee.created";
    public static final String ROUTING_EMPLOYEE_UPDATED = "employee.updated";
    public static final String ROUTING_EMPLOYEE_ACTIVATED = "employee.activated";
    public static final String ROUTING_EMPLOYEE_DEACTIVATED = "employee.deactivated";
    public static final String ROUTING_EMPLOYEE_DELETED = "employee.deleted";
    public static final String ROUTING_CUSTOMER_SUSPENDED = "customer.suspended";
    public static final String ROUTING_CUSTOMER_DEACTIVATED = "customer.deactivated";

    public static final String EVENT_ACCOUNT_STATUS_CHANGED = "AccountStatusChanged";
    public static final String EVENT_ACCOUNT_ACTIVATED = "AccountActivated";
    public static final String EVENT_ACCOUNT_SUSPENDED = "AccountSuspended";
    public static final String EVENT_ACCOUNT_DEACTIVATED = "AccountDeactivated";
    public static final String EVENT_ACCOUNT_DELETED = "AccountDeleted";
    public static final String EVENT_PERMISSIONS_INVALIDATED = "UserPermissionsInvalidated";
    public static final String EVENT_EMPLOYEE_CREATED = "EmployeeCreated";
    public static final String EVENT_EMPLOYEE_UPDATED = "EmployeeUpdated";
    public static final String EVENT_EMPLOYEE_ACTIVATED = "EmployeeActivated";
    public static final String EVENT_EMPLOYEE_DEACTIVATED = "EmployeeDeactivated";
    public static final String EVENT_EMPLOYEE_DELETED = "EmployeeDeleted";
    public static final String EVENT_CUSTOMER_SUSPENDED = "CustomerSuspended";
    public static final String EVENT_CUSTOMER_DEACTIVATED = "CustomerDeactivated";

    // Outbound Core Business events
    public static final String ROUTING_SERVICE_CREATED = "core.service.created";
    public static final String ROUTING_SERVICE_UPDATED = "core.service.updated";
    public static final String ROUTING_SERVICE_REQUEST_CREATED = "core.service-request.created";
    public static final String ROUTING_BOOKING_CREATED = "core.booking.created";
    public static final String ROUTING_BOOKING_CONFIRMED = "core.booking.confirmed";
    public static final String ROUTING_BOOKING_CANCELLED = "core.booking.cancelled";
    public static final String ROUTING_ORDER_ASSIGNED = "core.order.assigned";
    public static final String ROUTING_ORDER_STATUS_CHANGED = "core.order.status.changed";
    public static final String ROUTING_PAYMENT_INITIATED = "core.payment.initiated";
    public static final String ROUTING_PAYMENT_SUCCEEDED = "core.payment.succeeded";
    public static final String ROUTING_PAYMENT_FAILED = "core.payment.failed";
    public static final String ROUTING_REFUND_COMPLETED = "core.payment.refunded";

    public static final String EVENT_SERVICE_CREATED = "ServiceCreated";
    public static final String EVENT_SERVICE_UPDATED = "ServiceUpdated";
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
