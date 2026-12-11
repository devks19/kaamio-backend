package com.notification.main.shared.exception;

import com.notification.main.shared.constants.SecurityConstants;
import com.notification.main.shared.response.ApiResponse;
import com.notification.main.shared.utility.SensitiveDataRedactor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BaseNotificationException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotificationException(
            BaseNotificationException ex,
            HttpServletRequest request
    ) {
        ErrorCode code = ex.getErrorCode();
        String safeMessage = SensitiveDataRedactor.sanitizeErrorMessage(ex.getMessage(), 300);
        if (code.getHttpStatus().is5xxServerError()) {
            log.error("Notification service error [{}] on {}: {}", code.getCode(), request.getRequestURI(), safeMessage, ex);
        } else {
            log.warn("Notification domain rejection [{}] on {}: {}", code.getCode(), request.getRequestURI(), safeMessage);
        }
        return ResponseEntity.status(code.getHttpStatus())
                .body(ApiResponse.error(safeMessage, request.getRequestURI(), traceId(), code.getCode()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.getHttpStatus())
                .body(ApiResponse.validationError(
                        "Request validation failed",
                        request.getRequestURI(),
                        traceId(),
                        ErrorCode.VALIDATION_ERROR.getCode(),
                        fieldErrors
                ));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(v ->
                fieldErrors.putIfAbsent(v.getPropertyPath().toString(), v.getMessage())
        );
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.getHttpStatus())
                .body(ApiResponse.validationError(
                        "Constraint validation failed",
                        request.getRequestURI(),
                        traceId(),
                        ErrorCode.VALIDATION_ERROR.getCode(),
                        fieldErrors
                ));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class,
            MissingPathVariableException.class
    })
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(ErrorCode.INVALID_REQUEST.getHttpStatus())
                .body(ApiResponse.error(
                        "Malformed or invalid request payload or parameters",
                        request.getRequestURI(),
                        traceId(),
                        ErrorCode.INVALID_REQUEST.getCode()
                ));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiResponse.error(
                        "HTTP method is not supported for this endpoint",
                        request.getRequestURI(),
                        traceId(),
                        "METHOD_NOT_ALLOWED"
                ));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResponse.error(
                        "Unsupported request content type",
                        request.getRequestURI(),
                        traceId(),
                        "UNSUPPORTED_MEDIA_TYPE"
                ));
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleNotFound(Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.error(
                        "Requested endpoint was not found",
                        request.getRequestURI(),
                        traceId(),
                        "RESOURCE_NOT_FOUND"
                ));
    }

    @ExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class})
    public ResponseEntity<ApiResponse<Void>> handleConflict(Exception ex, HttpServletRequest request) {
        log.warn("Notification data conflict on {}: {}", request.getRequestURI(), ex.getClass().getSimpleName());
        return ResponseEntity.status(ErrorCode.DATA_CONFLICT.getHttpStatus())
                .body(ApiResponse.error(
                        "The request conflicted with the current state of the resource",
                        request.getRequestURI(),
                        traceId(),
                        ErrorCode.DATA_CONFLICT.getCode()
                ));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return ResponseEntity.status(ErrorCode.FORBIDDEN.getHttpStatus())
                .body(ApiResponse.error(
                        "You do not have permission to perform this operation",
                        request.getRequestURI(),
                        traceId(),
                        ErrorCode.FORBIDDEN.getCode()
                ));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        return ResponseEntity.status(ErrorCode.UNAUTHORIZED.getHttpStatus())
                .body(ApiResponse.error(
                        "Authentication is required to access this resource",
                        request.getRequestURI(),
                        traceId(),
                        ErrorCode.UNAUTHORIZED.getCode()
                ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled notification service exception on {}", request.getRequestURI(), ex);
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.getHttpStatus())
                .body(ApiResponse.error(
                        "An unexpected internal error occurred",
                        request.getRequestURI(),
                        traceId(),
                        ErrorCode.INTERNAL_ERROR.getCode()
                ));
    }

    private String traceId() {
        String traceId = MDC.get(SecurityConstants.MDC_TRACE_ID);
        return (traceId == null || traceId.isBlank()) ? "unavailable" : traceId;
    }
}
