package com.core.main.features.catalog.api.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record UpdateServiceRequest(
        @NotNull(message = "categoryId is required")
        UUID categoryId,

        @NotBlank(message = "Service name is required")
        @Size(min = 2, max = 160)
        String name,

        @Size(max = 1000)
        String description,

        @Min(5)
        @Max(1440)
        Integer estimatedDurationMinutes,

        @Min(1)
        Integer minQuantity,

        @Min(1)
        Integer maxQuantity,

        Boolean available,

        String metadataJson,

        Long version
) {
}
