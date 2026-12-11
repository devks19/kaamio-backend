package com.core.main.features.payment.api.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record InitiatePaymentRequest(
        @NotNull(message = "orderId is required")
        UUID orderId,

        @Size(max = 32)
        String provider
) {
}
