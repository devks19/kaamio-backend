package com.gateway.main.infrastructure.security;

import com.gateway.main.shared.exception.ErrorCode;

public class JwtTokenException extends RuntimeException {

    private final ErrorCode errorCode;

    public JwtTokenException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
