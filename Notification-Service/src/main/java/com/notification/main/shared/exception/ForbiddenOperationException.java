package com.notification.main.shared.exception;

public class ForbiddenOperationException extends BaseNotificationException {
    public ForbiddenOperationException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
