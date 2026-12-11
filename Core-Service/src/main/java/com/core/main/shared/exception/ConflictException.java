package com.core.main.shared.exception;

public class ConflictException extends BaseCoreException {
    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
