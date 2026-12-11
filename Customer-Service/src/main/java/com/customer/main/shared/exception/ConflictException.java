package com.customer.main.shared.exception;

public class ConflictException extends BaseCustomerException {
    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
