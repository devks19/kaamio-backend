package com.user.main.shared.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Standard Kaamio REST API response envelope")
public record ApiResponse<T>(
        @Schema(description = "True when the request failed", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("isError") boolean isError,
        @Schema(description = "Human-readable status or error message", example = "User profile retrieved successfully", requiredMode = Schema.RequiredMode.REQUIRED)
        String message,
        @Schema(description = "Response payload or null on error/void success", nullable = true)
        T data,
        @Schema(description = "Request/response metadata and optional pagination or error details", requiredMode = Schema.RequiredMode.REQUIRED)
        ApiMetadata metadata
) {
    public static <T> ApiResponse<T> success(String message, T data, String path, String traceId) {
        return new ApiResponse<>(false, message, data, ApiMetadata.success(path, traceId));
    }

    public static <T> ApiResponse<T> paged(
            String message,
            T data,
            String path,
            String traceId,
            PaginationMetadata pagination
    ) {
        return new ApiResponse<>(false, message, data, ApiMetadata.paged(path, traceId, pagination));
    }

    public static <T> ApiResponse<T> error(String message, String path, String traceId, String errorCode) {
        return new ApiResponse<>(true, message, null, ApiMetadata.error(path, traceId, errorCode));
    }

    public static <T> ApiResponse<T> validationError(
            String message,
            String path,
            String traceId,
            String errorCode,
            Map<String, String> validationErrors
    ) {
        return new ApiResponse<>(true, message, null, ApiMetadata.validationError(path, traceId, errorCode, validationErrors));
    }
}
