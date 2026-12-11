package com.gateway.main.shared.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "GATEWAY_UNAUTHORIZED"),
    TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "GATEWAY_TOKEN_INVALID"),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "GATEWAY_TOKEN_EXPIRED"),
    TOKEN_REVOKED(HttpStatus.UNAUTHORIZED, "GATEWAY_TOKEN_REVOKED"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "GATEWAY_FORBIDDEN"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "GATEWAY_ROUTE_NOT_FOUND"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "GATEWAY_METHOD_NOT_ALLOWED"),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "GATEWAY_PAYLOAD_TOO_LARGE"),
    RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "GATEWAY_RATE_LIMIT_EXCEEDED"),
    BAD_GATEWAY(HttpStatus.BAD_GATEWAY, "BAD_GATEWAY"),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE"),
    GATEWAY_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "GATEWAY_TIMEOUT"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "GATEWAY_INTERNAL_ERROR");

    private final HttpStatus httpStatus;
    private final String code;

    ErrorCode(HttpStatus httpStatus, String code) {
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getCode() {
        return code;
    }
}
