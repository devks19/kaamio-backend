package com.core.main.features.payment.api.dto.response;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentResponse(
        UUID paymentId,
        String paymentReference,
        UUID orderId,
        UUID customerId,
        String provider,
        String providerPaymentId,
        BigDecimal amount,
        BigDecimal refundedAmount,
        String currency,
        PaymentStatus status,
        String failureReason,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<PaymentTransactionResponse> transactions
) {
    public static PaymentResponse from(PaymentEntity entity, List<PaymentTransactionResponse> transactions) {
        return new PaymentResponse(
                entity.getId(),
                entity.getPaymentReference(),
                entity.getOrderId(),
                entity.getCustomerId(),
                entity.getProvider(),
                entity.getProviderPaymentId(),
                entity.getAmount(),
                entity.getRefundedAmount(),
                entity.getCurrency(),
                entity.getStatus(),
                entity.getFailureReason(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                transactions
        );
    }
}
