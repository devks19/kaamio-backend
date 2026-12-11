package com.user.main.shared.exception;

public class ResourceNotFoundException extends BaseUserException {
    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
