package com.user.main.shared.exception;

public class TokenException extends BaseUserException {
    public TokenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
