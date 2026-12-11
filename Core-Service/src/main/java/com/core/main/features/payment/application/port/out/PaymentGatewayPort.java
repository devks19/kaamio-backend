package com.core.main.features.payment.application.port.out;

import com.core.main.features.order.domain.enums.PaymentStatus;

import java.math.BigDecimal;
import java.util.UUID;

public interface PaymentGatewayPort {

    GatewayInitiationResult initiatePayment(PaymentInitiationCommand command);

    GatewayStatusResult fetchPaymentStatus(String provider, String providerPaymentId);

    GatewayRefundResult initiateRefund(String provider, String providerPaymentId, BigDecimal amount, String currency, String idempotencyKey);

    void cancelPayment(String provider, String providerPaymentId);

    record PaymentInitiationCommand(
            UUID paymentId,
            UUID orderId,
            String paymentReference,
            String provider,
            BigDecimal amount,
            String currency,
            String idempotencyKey
    ) {
    }

    record GatewayInitiationResult(
            boolean uncertainTimeout,
            boolean declined,
            String providerPaymentId,
            PaymentStatus status,
            String message
    ) {
    }

    record GatewayStatusResult(
            boolean uncertain,
            String providerPaymentId,
            PaymentStatus authoritativeStatus,
            String message
    ) {
    }

    record GatewayRefundResult(
            boolean uncertainTimeout,
            boolean succeeded,
            String refundReference,
            String message
    ) {
    }
}
