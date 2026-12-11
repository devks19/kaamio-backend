package com.core.main.features.catalog.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServicePricingHistoryEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ServicePricingHistoryResponse(
        UUID historyId,
        UUID serviceId,
        int pricingVersion,
        PricingModel pricingModel,
        String currency,
        BigDecimal basePrice,
        BigDecimal unitPrice,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        BigDecimal taxRatePercent,
        BigDecimal platformFeePercent,
        int minQuantity,
        int maxQuantity,
        String changeReason,
        UUID changedBy,
        Instant effectiveFrom
) {
    public static ServicePricingHistoryResponse from(ServicePricingHistoryEntity entity) {
        return new ServicePricingHistoryResponse(
                entity.getId(),
                entity.getServiceId(),
                entity.getPricingVersion(),
                entity.getPricingModel(),
                entity.getCurrency(),
                entity.getBasePrice(),
                entity.getUnitPrice(),
                entity.getMinPrice(),
                entity.getMaxPrice(),
                entity.getTaxRatePercent(),
                entity.getPlatformFeePercent(),
                entity.getMinQuantity(),
                entity.getMaxQuantity(),
                entity.getChangeReason(),
                entity.getChangedBy(),
                entity.getEffectiveFrom()
        );
    }
}
