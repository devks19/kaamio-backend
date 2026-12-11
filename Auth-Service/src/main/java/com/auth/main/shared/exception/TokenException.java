package com.auth.main.shared.exception;

public class TokenException extends BaseAuthException {
    public TokenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
