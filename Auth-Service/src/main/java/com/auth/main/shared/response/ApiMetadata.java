package com.auth.main.shared.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Map;

@Schema(description = "Standard request/response metadata including tracing, error details, and pagination")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiMetadata(
        @Schema(description = "UTC timestamp when the response was produced", example = "2026-12-09T10:00:00Z")
        Instant timestamp,
        @Schema(description = "Request URI path", example = "/api/v1/auth/login")
        String path,
        @Schema(description = "Distributed trace correlation ID", example = "b4d8e9a1f23c4012")
        String traceId,
        @Schema(description = "Stable domain or gateway error code (present when isError=true)", nullable = true, example = "AUTH_INVALID_CREDENTIALS")
        String errorCode,
        @Schema(description = "Field-level validation failures keyed by field path", nullable = true)
        Map<String, String> validationErrors,
        @Schema(description = "Pagination details for paged list responses", nullable = true)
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

    public static ApiMetadata validationError(String path, String traceId, String errorCode, Map<String, String> validationErrors) {
        return new ApiMetadata(Instant.now(), path, traceId, errorCode, validationErrors, null);
    }
}
