package com.core.main.features.payment.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record RefundPaymentRequest(
        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "Refund amount must be positive")
        BigDecimal amount,

        @Size(max = 255)
        String reason
) {
}
