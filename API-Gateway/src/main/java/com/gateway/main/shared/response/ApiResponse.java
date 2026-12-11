package com.gateway.main.shared.response;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ApiResponse<T>(
        @JsonProperty("isError") boolean isError,
        String message,
        T data,
        ApiMetadata metadata
) {
    public static <T> ApiResponse<T> success(String message, T data, String path, String traceId) {
        return new ApiResponse<>(false, message, data, ApiMetadata.success(path, traceId));
    }

    public static <T> ApiResponse<T> error(String message, String path, String traceId, String errorCode) {
        return new ApiResponse<>(true, message, null, ApiMetadata.error(path, traceId, errorCode));
    }
}
