package com.scare.backend.global.error;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    AUTH_REQUIRED(HttpStatus.UNAUTHORIZED, "Authentication is required."),
    AUTH_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "User no longer exists."),
    AUTH_INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "Token is invalid."),
    AUTH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "Token has expired."),
    AUTH_FORBIDDEN(HttpStatus.FORBIDDEN, "Access is forbidden."),
    EMAIL_INVALID_CODE(HttpStatus.BAD_REQUEST, "Verification code is invalid."),
    EMAIL_VERIFICATION_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "Too many incorrect attempts. Request a new code."),
    EMAIL_NOT_VERIFIED(HttpStatus.BAD_REQUEST, "Email verification is required."),
    EMAIL_CODE_EXPIRED(HttpStatus.BAD_REQUEST, "Verification code has expired."),
    EMAIL_RESEND_TOO_SOON(HttpStatus.TOO_MANY_REQUESTS, "Please wait before requesting another verification code."),
    EMAIL_DELIVERY_FAILED(HttpStatus.SERVICE_UNAVAILABLE, "Verification email could not be sent. Please retry."),
    USER_ALREADY_EXISTS(HttpStatus.CONFLICT, "Email is already registered."),
    USER_WITHDRAWN(HttpStatus.FORBIDDEN, "Withdrawn users cannot authenticate."),
    PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "현재 비밀번호가 일치하지 않습니다."),
    PASSWORD_UNCHANGED(HttpStatus.BAD_REQUEST, "이전 비밀번호와 동일합니다"),
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "Request validation failed."),
    RESOURCE_CONFLICT(HttpStatus.CONFLICT, "Resource conflicts with existing data."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return name();
    }

    public String getMessage() {
        return message;
    }
}
