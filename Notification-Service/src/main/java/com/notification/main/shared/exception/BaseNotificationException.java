package com.notification.main.shared.exception;

public abstract class BaseNotificationException extends RuntimeException {

    private final ErrorCode errorCode;

    protected BaseNotificationException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    protected BaseNotificationException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
