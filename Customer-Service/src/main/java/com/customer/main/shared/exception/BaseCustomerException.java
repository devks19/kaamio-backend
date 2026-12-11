package com.customer.main.shared.exception;

public class BaseCustomerException extends RuntimeException {

    private final ErrorCode errorCode;

    public BaseCustomerException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BaseCustomerException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
