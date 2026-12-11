package com.core.main.shared.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "PaginationMetadata", description = "Zero-indexed page metadata")
public record PaginationMetadata(
        @Schema(description = "Zero-based page index", example = "0")
        int page,
        @Schema(description = "Page size", example = "20")
        int size,
        @Schema(description = "Total elements", example = "120")
        long totalElements,
        @Schema(description = "Total pages", example = "6")
        int totalPages,
        @Schema(description = "First page flag", example = "true")
        boolean first,
        @Schema(description = "Last page flag", example = "false")
        boolean last
) {
}
