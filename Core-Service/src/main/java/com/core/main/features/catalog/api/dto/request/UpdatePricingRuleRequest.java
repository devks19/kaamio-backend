package com.core.main.features.catalog.api.dto.request;

import com.core.main.features.catalog.domain.enums.PricingModel;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record UpdatePricingRuleRequest(
        @NotNull(message = "Pricing model is required")
        PricingModel pricingModel,

        @Pattern(regexp = "^[A-Za-z]{3}$", message = "Currency must be a 3-letter ISO code")
        String currency,

        @NotNull(message = "basePrice is required")
        @DecimalMin("0.00")
        BigDecimal basePrice,

        @NotNull(message = "unitPrice is required")
        @DecimalMin("0.00")
        BigDecimal unitPrice,

        @NotNull(message = "minPrice is required")
        @DecimalMin("0.00")
        BigDecimal minPrice,

        @NotNull(message = "maxPrice is required")
        @DecimalMin("0.00")
        BigDecimal maxPrice,

        @NotNull(message = "taxRatePercent is required")
        @DecimalMin("0.00")
        @DecimalMax("100.00")
        BigDecimal taxRatePercent,

        @NotNull(message = "platformFeePercent is required")
        @DecimalMin("0.00")
        @DecimalMax("100.00")
        BigDecimal platformFeePercent,

        @Min(1)
        Integer minQuantity,

        @Min(1)
        Integer maxQuantity,

        Long version,

        @Size(max = 255)
        String changeReason
) {
}
