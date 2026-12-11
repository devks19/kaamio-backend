package com.auth.main.shared.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Pagination summary for list endpoints")
public record PaginationMetadata(
        @Schema(description = "Zero-based current page index", example = "0")
        int page,
        @Schema(description = "Requested page size", example = "20")
        int size,
        @Schema(description = "Total matching records", example = "125")
        long totalElements,
        @Schema(description = "Total available pages", example = "7")
        int totalPages,
        @Schema(description = "True when this is the first page", example = "true")
        boolean first,
        @Schema(description = "True when this is the last page", example = "false")
        boolean last
) {
}
