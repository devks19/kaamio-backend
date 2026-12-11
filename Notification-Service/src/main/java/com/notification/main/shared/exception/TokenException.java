package com.notification.main.shared.exception;

public class TokenException extends BaseNotificationException {
    public TokenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
