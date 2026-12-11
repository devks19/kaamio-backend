package com.core.main.features.assignment.api.dto.request;

import com.core.main.features.assignment.domain.enums.ProviderSourceType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

public record UpsertProviderAvailabilityRequest(
        @NotNull(message = "sourceType is required")
        ProviderSourceType sourceType,

        @Size(max = 40)
        String providerCode,

        @NotBlank(message = "displayName is required")
        @Size(max = 160)
        String displayName,

        Boolean available,

        Double latitude,

        Double longitude,

        @DecimalMin("1.0")
        @DecimalMax("500.0")
        Double serviceRadiusKm,

        @Min(1)
        @Max(50)
        Integer maxConcurrentOrders,

        @DecimalMin("0.00")
        @DecimalMax("5.00")
        BigDecimal rating,

        Set<UUID> capableServiceIds
) {
}
