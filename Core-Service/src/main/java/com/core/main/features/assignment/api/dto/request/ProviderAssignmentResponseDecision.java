package com.core.main.features.assignment.api.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProviderAssignmentResponseDecision(
        @NotNull(message = "accepted flag is required")
        Boolean accepted,

        @Size(max = 255)
        String notes
) {
}
