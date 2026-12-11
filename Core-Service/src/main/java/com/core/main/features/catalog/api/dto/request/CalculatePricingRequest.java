package com.core.main.features.catalog.api.dto.request;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;
import java.util.UUID;

public record CalculatePricingRequest(
        UUID customerId,

        @DecimalMin(value = "0.01", message = "quantity must be positive")
        BigDecimal quantity,

        @DecimalMin(value = "0.00", message = "proposedQuoteAmount cannot be negative")
        BigDecimal proposedQuoteAmount
) {
}
