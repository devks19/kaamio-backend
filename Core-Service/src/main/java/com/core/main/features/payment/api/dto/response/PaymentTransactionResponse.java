package com.core.main.features.payment.api.dto.response;

import com.core.main.features.order.domain.enums.PaymentStatus;
import com.core.main.features.payment.domain.enums.PaymentTransactionType;
import com.core.main.features.payment.infrastructure.persistence.entity.PaymentTransactionEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentTransactionResponse(
        UUID transactionId,
        PaymentTransactionType transactionType,
        PaymentStatus status,
        BigDecimal amount,
        String currency,
        String externalReference,
        String notes,
        Instant createdAt
) {
    public static PaymentTransactionResponse from(PaymentTransactionEntity entity) {
        return new PaymentTransactionResponse(
                entity.getId(),
                entity.getTransactionType(),
                entity.getStatus(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getExternalReference(),
                entity.getNotes(),
                entity.getCreatedAt()
        );
    }
}
