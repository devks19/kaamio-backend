package com.core.main.features.catalog.api.dto.request;

import com.core.main.features.catalog.domain.enums.PricingModel;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateServiceRequest(
        @NotNull(message = "categoryId is required")
        UUID categoryId,

        @NotBlank(message = "Service code is required")
        @Size(min = 2, max = 40)
        @Pattern(regexp = "^[A-Za-z0-9_-]+$")
        String code,

        @NotBlank(message = "Service name is required")
        @Size(min = 2, max = 160)
        String name,

        @Size(max = 1000)
        String description,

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

        @DecimalMin("0.00")
        @DecimalMax("100.00")
        BigDecimal taxRatePercent,

        @DecimalMin("0.00")
        @DecimalMax("100.00")
        BigDecimal platformFeePercent,

        @Min(5)
        @Max(1440)
        Integer estimatedDurationMinutes,

        @Min(1)
        Integer minQuantity,

        @Min(1)
        Integer maxQuantity,

        Boolean available,

        String metadataJson
) {
}
