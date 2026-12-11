package com.gateway.main.shared.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiMetadata(
        Instant timestamp,
        String path,
        String traceId,
        String errorCode,
        Map<String, String> validationErrors
) {
    public static ApiMetadata success(String path, String traceId) {
        return new ApiMetadata(Instant.now(), path, traceId, null, null);
    }

    public static ApiMetadata error(String path, String traceId, String errorCode) {
        return new ApiMetadata(Instant.now(), path, traceId, errorCode, null);
    }
}
