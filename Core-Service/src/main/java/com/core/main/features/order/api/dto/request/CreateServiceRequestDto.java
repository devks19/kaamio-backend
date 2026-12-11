package com.core.main.features.order.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreateServiceRequestDto(
        @NotNull(message = "customerId is required")
        UUID customerId,

        UUID addressId,

        @NotNull(message = "serviceId is required")
        UUID serviceId,

        @DecimalMin(value = "0.01", message = "requestedQuantity must be positive")
        BigDecimal requestedQuantity,

        @DecimalMin(value = "0.00", message = "proposedQuoteAmount cannot be negative")
        BigDecimal proposedQuoteAmount,

        Instant preferredStartAt,

        Instant preferredEndAt,

        Double latitude,

        Double longitude,

        @Size(max = 1000)
        String notes
) {
}
