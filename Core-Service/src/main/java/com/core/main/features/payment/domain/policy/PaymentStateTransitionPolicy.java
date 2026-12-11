package com.core.main.features.payment.domain.policy;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.shared.exception.ConflictException;
import com.core.main.shared.exception.ErrorCode;

/**
 * Enforces payment lifecycle invariants and prevents out-of-order regressions.
 */
public final class PaymentStateTransitionPolicy {

    private PaymentStateTransitionPolicy() {
    }

    public static boolean canApplyWebhook(PaymentStatus current, PaymentStatus incoming) {
        if (current == incoming) {
            return false;
        }
        return switch (current) {
            case INITIATED, PENDING, REQUIRES_RECONCILIATION -> incoming == PaymentStatus.SUCCEEDED
                    || incoming == PaymentStatus.FAILED
                    || incoming == PaymentStatus.CANCELLED
                    || incoming == PaymentStatus.REQUIRES_RECONCILIATION;
            case SUCCEEDED -> incoming == PaymentStatus.REFUNDED || incoming == PaymentStatus.PARTIALLY_REFUNDED;
            case REFUND_PENDING, PARTIALLY_REFUNDED ->
                    incoming == PaymentStatus.REFUNDED || incoming == PaymentStatus.PARTIALLY_REFUNDED;
            case FAILED, CANCELLED, REFUNDED, UNPAID -> false;
        };
    }

    public static void assertCancellable(PaymentStatus current) {
        if (current != PaymentStatus.INITIATED
                && current != PaymentStatus.PENDING
                && current != PaymentStatus.REQUIRES_RECONCILIATION) {
            throw new ConflictException(
                    ErrorCode.PAYMENT_STATE_CONFLICT,
                    "Payment in status " + current + " cannot be cancelled"
            );
        }
    }

    public static void assertRefundable(PaymentStatus current) {
        if (current != PaymentStatus.SUCCEEDED && current != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new ConflictException(
                    ErrorCode.PAYMENT_STATE_CONFLICT,
                    "Only SUCCEEDED or PARTIALLY_REFUNDED payments can be refunded (current: " + current + ")"
            );
        }
    }
}
