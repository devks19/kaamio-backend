package com.notification.main.shared.exception;

public class ConflictException extends BaseNotificationException {
    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
