package com.notification.main.shared.exception;

public class ResourceNotFoundException extends BaseNotificationException {
    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
