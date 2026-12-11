package com.employee.main.shared.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "PaginationMetadata", description = "Zero-indexed page metadata")
public record PaginationMetadata(
        @Schema(description = "Zero-based page index", example = "0")
        int page,
        @Schema(description = "Page size", example = "20")
        int size,
        @Schema(description = "Total matching elements", example = "42")
        long totalElements,
        @Schema(description = "Total pages", example = "3")
        int totalPages,
        @Schema(description = "First page indicator", example = "true")
        boolean first,
        @Schema(description = "Last page indicator", example = "false")
        boolean last
) {
}
