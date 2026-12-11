package com.customer.main.shared.exception;

public class ForbiddenOperationException extends BaseCustomerException {
    public ForbiddenOperationException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
