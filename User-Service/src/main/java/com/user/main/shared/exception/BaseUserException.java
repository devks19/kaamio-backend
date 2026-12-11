package com.user.main.shared.exception;

public class BaseUserException extends RuntimeException {

    private final ErrorCode errorCode;

    public BaseUserException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BaseUserException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
