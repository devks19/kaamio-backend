package com.customer.main.shared.exception;

public class TokenException extends BaseCustomerException {
    public TokenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
