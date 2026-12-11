package com.notification.main.features.notification.domain.enums;

public enum DeliveryStatus {
    PENDING,
    PROCESSING,
    ACCEPTED,
    SENT,
    DELIVERED,
    FAILED,
    RETRY_SCHEDULED,
    EXPIRED,
    CANCELLED,
    UNKNOWN
}
