package com.core.main.features.catalog.api.dto.response;

import com.core.main.features.catalog.domain.enums.PricingModel;

import java.math.BigDecimal;
import java.util.UUID;

public record ServiceSummaryResponse(
        UUID serviceId,
        UUID categoryId,
        String categoryName,
        String code,
        String name,
        PricingModel pricingModel,
        String currency,
        BigDecimal basePrice,
        BigDecimal unitPrice,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        int pricingVersion,
        int estimatedDurationMinutes,
        boolean available,
        boolean active
) {
}
