package com.auth.main.shared.exception;

public class ConflictException extends BaseAuthException {
    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
