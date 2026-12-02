package com.scare.backend.domain.auth.dto;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
public record LoginRequest(@NotBlank @Email @Size(max = 255) String email,
        @NotBlank String password, Boolean rememberSession) {
    public LoginRequest(String email, String password) { this(email, password, false); }
    @Override public String toString() { return "LoginRequest"; }
}
