package com.auth.main.shared.exception;

public class ForbiddenOperationException extends BaseAuthException {
    public ForbiddenOperationException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
