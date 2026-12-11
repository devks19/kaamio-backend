package com.user.main.shared.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Map;

@Schema(name = "ApiMetadata", description = "Response trace, timing, pagination, and error metadata")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiMetadata(
        @Schema(description = "UTC response generation timestamp", example = "2026-12-09T10:00:00Z")
        Instant timestamp,
        @Schema(description = "Request URI path", example = "/api/v1/users/me")
        String path,
        @Schema(description = "Distributed trace identifier", example = "trace-id")
        String traceId,
        @Schema(description = "Stable domain error code when isError=true", example = "USER_NOT_FOUND", nullable = true)
        String errorCode,
        @Schema(description = "Field-level validation errors keyed by field name when HTTP 400 occurs", nullable = true)
        Map<String, String> validationErrors,
        @Schema(description = "Pagination details included for paged list responses", nullable = true)
        PaginationMetadata pagination
) {
    public static ApiMetadata success(String path, String traceId) {
        return new ApiMetadata(Instant.now(), path, traceId, null, null, null);
    }

    public static ApiMetadata paged(String path, String traceId, PaginationMetadata pagination) {
        return new ApiMetadata(Instant.now(), path, traceId, null, null, pagination);
    }

    public static ApiMetadata error(String path, String traceId, String errorCode) {
        return new ApiMetadata(Instant.now(), path, traceId, errorCode, null, null);
    }

    public static ApiMetadata validationError(
            String path,
            String traceId,
            String errorCode,
            Map<String, String> validationErrors
    ) {
        return new ApiMetadata(Instant.now(), path, traceId, errorCode, validationErrors, null);
    }
}
