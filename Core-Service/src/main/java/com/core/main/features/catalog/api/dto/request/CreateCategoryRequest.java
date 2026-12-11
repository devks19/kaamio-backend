package com.core.main.features.catalog.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateCategoryRequest(
        @NotBlank(message = "Category code is required")
        @Size(min = 2, max = 32, message = "Category code must be between 2 and 32 characters")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Category code must contain only letters, digits, underscores, or hyphens")
        String code,

        @NotBlank(message = "Category name is required")
        @Size(min = 2, max = 120, message = "Category name must be between 2 and 120 characters")
        String name,

        @Size(max = 255, message = "Description must not exceed 255 characters")
        String description,

        Integer displayOrder
) {
}
