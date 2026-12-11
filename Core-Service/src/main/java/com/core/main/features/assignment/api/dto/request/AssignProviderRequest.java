package com.core.main.features.assignment.api.dto.request;

import jakarta.validation.constraints.Size;

import java.util.UUID;

public record AssignProviderRequest(
        UUID providerId,

        @Size(max = 255)
        String notes
) {
}
