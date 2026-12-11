package com.auth.main.shared.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Standard Kaamio platform API response envelope")
public record ApiResponse<T>(
        @Schema(description = "True when the request failed; false for successful operations", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
        @JsonProperty("isError") boolean isError,
        @Schema(description = "Human-readable outcome message", example = "Operation completed successfully", requiredMode = Schema.RequiredMode.REQUIRED)
        String message,
        @Schema(description = "Typed payload on success, or null when no body/error", nullable = true)
        T data,
        @Schema(description = "Request trace, timestamp, error code, or pagination metadata", requiredMode = Schema.RequiredMode.REQUIRED)
        ApiMetadata metadata
) {
    public static <T> ApiResponse<T> success(String message, T data, String path, String traceId) {
        return new ApiResponse<>(false, message, data, ApiMetadata.success(path, traceId));
    }

    public static <T> ApiResponse<T> paged(String message, T data, String path, String traceId, PaginationMetadata pagination) {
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
            java.util.Map<String, String> validationErrors
    ) {
        return new ApiResponse<>(true, message, null, ApiMetadata.validationError(path, traceId, errorCode, validationErrors));
    }
}
