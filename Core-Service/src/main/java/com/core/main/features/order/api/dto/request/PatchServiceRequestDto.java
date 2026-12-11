package com.core.main.features.order.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PatchServiceRequestDto(
        UUID addressId,

        @DecimalMin(value = "0.01", message = "requestedQuantity must be positive")
        BigDecimal requestedQuantity,

        @DecimalMin(value = "0.00", message = "proposedQuoteAmount cannot be negative")
        BigDecimal proposedQuoteAmount,

        Instant preferredStartAt,

        Instant preferredEndAt,

        Double latitude,

        Double longitude,

        @Size(max = 1000)
        String notes,

        Long version
) {
}
