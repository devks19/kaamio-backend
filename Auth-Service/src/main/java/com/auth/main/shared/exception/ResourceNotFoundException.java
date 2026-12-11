package com.auth.main.shared.exception;

public class ResourceNotFoundException extends BaseAuthException {
    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
