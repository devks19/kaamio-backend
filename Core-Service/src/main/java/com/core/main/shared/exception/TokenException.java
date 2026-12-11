package com.core.main.shared.exception;

public class TokenException extends BaseCoreException {
    public TokenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
