package com.user.main.shared.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "USER_VALIDATION_ERROR"),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "USER_INVALID_REQUEST"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "USER_UNAUTHORIZED"),
    TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "USER_TOKEN_INVALID"),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "USER_TOKEN_EXPIRED"),
    TOKEN_REVOKED(HttpStatus.UNAUTHORIZED, "USER_TOKEN_REVOKED"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "USER_FORBIDDEN"),
    ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "USER_ACCOUNT_SUSPENDED"),
    ACCOUNT_DEACTIVATED(HttpStatus.FORBIDDEN, "USER_ACCOUNT_DEACTIVATED"),
    PROFILE_DEACTIVATED(HttpStatus.FORBIDDEN, "USER_PROFILE_DEACTIVATED"),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "USER_NOT_FOUND"),
    PROFILE_ALREADY_EXISTS(HttpStatus.CONFLICT, "USER_PROFILE_ALREADY_EXISTS"),
    INVALID_PROFILE_STATE(HttpStatus.CONFLICT, "USER_INVALID_PROFILE_STATE"),
    DATA_CONFLICT(HttpStatus.CONFLICT, "USER_DATA_CONFLICT"),
    EXTERNAL_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "USER_AUTH_SERVICE_UNAVAILABLE"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "USER_INTERNAL_ERROR");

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
