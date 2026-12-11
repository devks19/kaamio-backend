package com.employee.main.shared.exception;

public class ConflictException extends BaseEmployeeException {
    public ConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
