package com.customer.main.shared.exception;

public class ResourceNotFoundException extends BaseCustomerException {
    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
