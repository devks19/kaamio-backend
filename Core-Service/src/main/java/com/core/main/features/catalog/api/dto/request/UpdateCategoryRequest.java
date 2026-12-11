package com.core.main.features.catalog.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateCategoryRequest(
        @NotBlank(message = "Category code is required")
        @Size(min = 2, max = 32)
        @Pattern(regexp = "^[A-Za-z0-9_-]+$")
        String code,

        @NotBlank(message = "Category name is required")
        @Size(min = 2, max = 120)
        String name,

        @Size(max = 255)
        String description,

        Integer displayOrder,

        Boolean active,

        Long version
) {
}
