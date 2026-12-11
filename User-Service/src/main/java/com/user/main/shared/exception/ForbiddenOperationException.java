package com.user.main.shared.exception;

public class ForbiddenOperationException extends BaseUserException {
    public ForbiddenOperationException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
