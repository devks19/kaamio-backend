package com.employee.main.shared.exception;

public class TokenException extends BaseEmployeeException {
    public TokenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
