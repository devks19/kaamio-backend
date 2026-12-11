package com.core.main.shared.exception;

public class ResourceNotFoundException extends BaseCoreException {
    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
