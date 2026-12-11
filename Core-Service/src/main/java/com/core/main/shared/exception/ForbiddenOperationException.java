package com.core.main.shared.exception;

public class ForbiddenOperationException extends BaseCoreException {
    public ForbiddenOperationException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
