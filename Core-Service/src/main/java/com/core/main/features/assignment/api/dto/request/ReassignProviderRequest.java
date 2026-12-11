package com.core.main.features.assignment.api.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ReassignProviderRequest(
        @NotNull(message = "targetProviderId is required")
        UUID targetProviderId,

        @Size(max = 255)
        String reason
) {
}
