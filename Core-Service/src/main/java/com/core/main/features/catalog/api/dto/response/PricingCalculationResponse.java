package com.core.main.features.catalog.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.infrastructure.persistence.entity.PricingCalculationEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PricingCalculationResponse(
        UUID calculationId,
        UUID serviceId,
        int pricingVersion,
        PricingModel pricingModel,
        String referenceType,
        UUID referenceId,
        UUID customerId,
        String currency,
        BigDecimal quantity,
        BigDecimal proposedQuoteAmount,
        BigDecimal basePrice,
        BigDecimal unitPrice,
        BigDecimal subtotalAmount,
        BigDecimal platformFeeAmount,
        BigDecimal taxAmount,
        BigDecimal totalAmount,
        UUID calculatedBy,
        Instant calculatedAt
) {
    public static PricingCalculationResponse from(PricingCalculationEntity entity) {
        return new PricingCalculationResponse(
                entity.getId(),
                entity.getServiceId(),
                entity.getPricingVersion(),
                entity.getPricingModel(),
                entity.getReferenceType(),
                entity.getReferenceId(),
                entity.getCustomerId(),
                entity.getCurrency(),
                entity.getQuantity(),
                entity.getProposedQuoteAmount(),
                entity.getBasePrice(),
                entity.getUnitPrice(),
                entity.getSubtotalAmount(),
                entity.getPlatformFeeAmount(),
                entity.getTaxAmount(),
                entity.getTotalAmount(),
                entity.getCalculatedBy(),
                entity.getCalculatedAt()
        );
    }
}
