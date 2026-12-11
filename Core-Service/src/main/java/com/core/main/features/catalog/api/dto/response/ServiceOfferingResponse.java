package com.core.main.features.catalog.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;
import com.core.main.features.catalog.infrastructure.persistence.entity.ServiceOfferingEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ServiceOfferingResponse(
        UUID serviceId,
        UUID categoryId,
        String categoryCode,
        String categoryName,
        String code,
        String name,
        String description,
        PricingModel pricingModel,
        String currency,
        BigDecimal basePrice,
        BigDecimal unitPrice,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        BigDecimal taxRatePercent,
        BigDecimal platformFeePercent,
        int pricingVersion,
        int estimatedDurationMinutes,
        int minQuantity,
        int maxQuantity,
        boolean available,
        boolean active,
        String metadataJson,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public static ServiceOfferingResponse from(ServiceOfferingEntity entity) {
        return new ServiceOfferingResponse(
                entity.getId(),
                entity.getCategory().getId(),
                entity.getCategory().getCode(),
                entity.getCategory().getName(),
                entity.getCode(),
                entity.getName(),
                entity.getDescription(),
                entity.getPricingModel(),
                entity.getCurrency(),
                entity.getBasePrice(),
                entity.getUnitPrice(),
                entity.getMinPrice(),
                entity.getMaxPrice(),
                entity.getTaxRatePercent(),
                entity.getPlatformFeePercent(),
                entity.getPricingVersion(),
                entity.getEstimatedDurationMinutes(),
                entity.getMinQuantity(),
                entity.getMaxQuantity(),
                entity.isAvailable(),
                entity.isActive(),
                entity.getMetadataJson(),
                entity.getVersion(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
