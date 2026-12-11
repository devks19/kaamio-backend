package com.user.main.shared.exception;

public class ValidationException extends BaseUserException {
    public ValidationException(String message) {
        super(ErrorCode.VALIDATION_ERROR, message);
    }
}
