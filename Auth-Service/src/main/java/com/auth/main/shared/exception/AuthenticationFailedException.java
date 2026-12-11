package com.auth.main.shared.exception;

public class AuthenticationFailedException extends BaseAuthException {
    public AuthenticationFailedException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
