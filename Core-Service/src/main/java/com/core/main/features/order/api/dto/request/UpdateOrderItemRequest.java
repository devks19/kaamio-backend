package com.core.main.features.order.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record UpdateOrderItemRequest(
        @NotNull(message = "quantity is required")
        @DecimalMin(value = "0.01", message = "quantity must be positive")
        BigDecimal quantity,

        @DecimalMin(value = "0.00", message = "proposedQuoteAmount cannot be negative")
        BigDecimal proposedQuoteAmount,

        @Size(max = 500)
        String notes
) {
}
