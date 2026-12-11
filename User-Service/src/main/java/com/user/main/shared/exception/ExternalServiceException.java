package com.user.main.shared.exception;

public class ExternalServiceException extends BaseUserException {
    public ExternalServiceException(String message, Throwable cause) {
        super(ErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, message, cause);
    }
}
