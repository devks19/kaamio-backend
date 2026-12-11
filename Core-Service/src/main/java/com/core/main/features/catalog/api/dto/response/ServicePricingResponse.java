package com.core.main.features.catalog.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;

import java.math.BigDecimal;
import java.util.UUID;

public record ServicePricingResponse(
        UUID serviceId,
        String serviceCode,
        PricingModel pricingModel,
        String currency,
        BigDecimal basePrice,
        BigDecimal unitPrice,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        BigDecimal taxRatePercent,
        BigDecimal platformFeePercent,
        int pricingVersion,
        int minQuantity,
        int maxQuantity,
        long version
) {
    public static ServicePricingResponse from(ServiceOfferingEntity entity) {
        return new ServicePricingResponse(
                entity.getId(),
                entity.getCode(),
                entity.getPricingModel(),
                entity.getCurrency(),
                entity.getBasePrice(),
                entity.getUnitPrice(),
                entity.getMinPrice(),
                entity.getMaxPrice(),
                entity.getTaxRatePercent(),
                entity.getPlatformFeePercent(),
                entity.getPricingVersion(),
                entity.getMinQuantity(),
                entity.getMaxQuantity(),
                entity.getVersion()
        );
    }
}
