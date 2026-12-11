package com.user.main.shared.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "PaginationMetadata", description = "Zero-indexed page metadata")
public record PaginationMetadata(
        @Schema(description = "Zero-based page index", example = "0")
        int page,
        @Schema(description = "Page size", example = "20")
        int size,
        @Schema(description = "Total matching elements", example = "120")
        long totalElements,
        @Schema(description = "Total available pages", example = "6")
        int totalPages,
        @Schema(description = "Whether this is the first page", example = "true")
        boolean first,
        @Schema(description = "Whether this is the last page", example = "false")
        boolean last
) {
}
