package com.core.main.features.order.api.dto.request;

import jakarta.validation.constraints.Size;

public record CancelBookingRequest(
        @Size(max = 255)
        String reason
) {
}
