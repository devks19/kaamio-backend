package com.employee.main.shared.exception;

public class ResourceNotFoundException extends BaseEmployeeException {
    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
