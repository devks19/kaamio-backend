package com.core.main.features.payment.domain.enums;

public enum PaymentTransactionType {
    INITIATE,
    PENDING_CONFIRMATION,
    CAPTURE,
    FAILURE,
    CANCEL,
    REFUND,
    RECONCILE
}
