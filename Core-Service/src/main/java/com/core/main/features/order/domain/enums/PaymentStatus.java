package com.core.main.features.order.domain.enums;

public enum PaymentStatus {
    UNPAID,
    INITIATED,
    PENDING,
    REQUIRES_RECONCILIATION,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    REFUND_PENDING,
    REFUNDED,
    PARTIALLY_REFUNDED
}
