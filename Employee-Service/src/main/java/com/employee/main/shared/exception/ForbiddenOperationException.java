package com.employee.main.shared.exception;

public class ForbiddenOperationException extends BaseEmployeeException {
    public ForbiddenOperationException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
