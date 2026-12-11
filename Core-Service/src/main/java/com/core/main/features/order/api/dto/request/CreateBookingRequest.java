package com.core.main.features.order.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CreateBookingRequest(
        UUID serviceRequestId,

        @NotNull(message = "customerId is required")
        UUID customerId,

        UUID addressId,

        @NotNull(message = "serviceId is required")
        UUID serviceId,

        @DecimalMin(value = "0.01", message = "quantity must be positive")
        BigDecimal quantity,

        @DecimalMin(value = "0.00", message = "proposedQuoteAmount cannot be negative")
        BigDecimal proposedQuoteAmount,

        @NotNull(message = "scheduledStartAt is required")
        Instant scheduledStartAt,

        @NotNull(message = "scheduledEndAt is required")
        Instant scheduledEndAt,

        Double latitude,

        Double longitude
) {
}
