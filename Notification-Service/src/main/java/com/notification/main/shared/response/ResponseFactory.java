package com.notification.main.shared.response;

import com.notification.main.shared.constants.SecurityConstants;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ResponseFactory {

    public <T> ResponseEntity<ApiResponse<T>> ok(String message, T data, HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success(message, data, request.getRequestURI(), currentTraceId()));
    }

    public <T> ResponseEntity<ApiResponse<T>> created(String message, T data, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(message, data, request.getRequestURI(), currentTraceId()));
    }

    public <T> ResponseEntity<ApiResponse<List<T>>> paged(String message, Page<T> page, HttpServletRequest request) {
        PaginationMetadata pagination = new PaginationMetadata(
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isFirst(),
                page.isLast()
        );
        return ResponseEntity.ok(ApiResponse.paged(message, page.getContent(), request.getRequestURI(), currentTraceId(), pagination));
    }

    public ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().build();
    }

    public String currentTraceId() {
        String traceId = MDC.get(SecurityConstants.MDC_TRACE_ID);
        return (traceId == null || traceId.isBlank()) ? "unavailable" : traceId;
    }
}
