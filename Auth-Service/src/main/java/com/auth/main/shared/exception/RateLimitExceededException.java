package com.auth.main.shared.exception;

public class RateLimitExceededException extends BaseAuthException {
    public RateLimitExceededException(String message) {
        super(ErrorCode.RATE_LIMIT_EXCEEDED, message);
    }
}
