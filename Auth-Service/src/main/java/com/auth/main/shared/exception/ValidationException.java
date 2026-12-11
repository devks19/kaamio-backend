package com.auth.main.shared.exception;

public class ValidationException extends BaseAuthException {
    public ValidationException(String message) {
        super(ErrorCode.VALIDATION_ERROR, message);
    }
}
