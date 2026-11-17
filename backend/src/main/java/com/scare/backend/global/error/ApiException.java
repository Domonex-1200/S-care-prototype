package com.scare.backend.global.error;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public ApiException(ErrorCode error) {
        this(error, error.getMessage());
    }

    public ApiException(ErrorCode error, String message) {
        this(error.getStatus(), error.getCode(), message);
    }

    public ApiException(HttpStatus status, ErrorCode error) {
        this(status, error.getCode(), error.getMessage());
    }

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
