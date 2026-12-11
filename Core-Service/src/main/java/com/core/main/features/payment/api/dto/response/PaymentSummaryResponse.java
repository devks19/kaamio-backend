package com.core.main.features.payment.api.dto.response;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentSummaryResponse(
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
        Instant createdAt,
        Instant updatedAt
) {
    public static PaymentSummaryResponse from(PaymentEntity entity) {
        return new PaymentSummaryResponse(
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
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
