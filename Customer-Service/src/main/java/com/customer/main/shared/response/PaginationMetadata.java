package com.customer.main.shared.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "PaginationMetadata", description = "Zero-indexed page metadata")
public record PaginationMetadata(
        @Schema(description = "Zero-based page index", example = "0")
        int page,
        @Schema(description = "Page size", example = "20")
        int size,
        @Schema(description = "Total elements", example = "84")
        long totalElements,
        @Schema(description = "Total pages", example = "5")
        int totalPages,
        @Schema(description = "First page indicator", example = "true")
        boolean first,
        @Schema(description = "Last page indicator", example = "false")
        boolean last
) {
}
