package com.employee.main.shared.exception;

public class BaseEmployeeException extends RuntimeException {

    private final ErrorCode errorCode;

    public BaseEmployeeException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BaseEmployeeException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
