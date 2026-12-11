package com.user.main.shared.exception;

public class ConflictException extends BaseUserException {
    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
