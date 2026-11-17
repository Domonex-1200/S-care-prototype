package com.scare.backend.global.error;

import com.scare.backend.domain.user.dto.PasswordChangeRequest;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.junit.jupiter.api.Assertions.*;

class GlobalExceptionHandlerTests {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void fieldMessagesAreTrimmedDeduplicatedAndSortedWithoutRejectedValues() throws Exception {
        var result = bindingResult();
        result.addError(fieldError("newPassword", " z error "));
        result.addError(fieldError("currentPassword", "a error"));
        result.addError(fieldError("newPassword", "z error"));
        result.addError(fieldError("newPassword", null));
        result.addError(fieldError("newPassword", " \t "));

        var response = handler.handleValidation(exception(result));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("VALIDATION_ERROR", response.getBody().code());
        assertEquals("a error; z error", response.getBody().message());
        assertFalse(response.getBody().message().contains("secret-password"));
        assertNotNull(response.getBody().timestamp());
    }

    @Test
    void missingFieldMessagesFallBackToExistingValidationMessage() throws Exception {
        var result = bindingResult();
        result.addError(fieldError("newPassword", null));
        result.addError(fieldError("currentPassword", "  "));
        assertEquals("Request validation failed.",
                handler.handleValidation(exception(result)).getBody().message());
    }

    @Test
    void globalErrorsWithoutFieldErrorsUseFallback() throws Exception {
        var result = bindingResult();
        result.addError(new ObjectError("request", "global error"));
        assertEquals("Request validation failed.",
                handler.handleValidation(exception(result)).getBody().message());
    }

    @Test
    void unexpectedErrorsKeepInternalDetailsOutOfResponse() {
        var response = handler.handleUnexpected(new IllegalStateException("secret database details"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("INTERNAL_SERVER_ERROR", response.getBody().code());
        assertEquals("An unexpected error occurred.", response.getBody().message());
        assertFalse(response.getBody().timestamp().isAfter(Instant.now()));
    }

    private BeanPropertyBindingResult bindingResult() {
        return new BeanPropertyBindingResult(new PasswordChangeRequest("secret-password", "bad"), "request");
    }

    private FieldError fieldError(String field, String message) {
        return new FieldError("request", field, "secret-password", false, null, null, message);
    }

    private MethodArgumentNotValidException exception(BeanPropertyBindingResult result) throws Exception {
        var method = getClass().getDeclaredMethod("request", PasswordChangeRequest.class);
        return new MethodArgumentNotValidException(new MethodParameter(method, 0), result);
    }

    private void request(PasswordChangeRequest request) {
    }
}
