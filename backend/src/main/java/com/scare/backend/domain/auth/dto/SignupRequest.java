package com.scare.backend.domain.auth.dto;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
public record SignupRequest(@NotBlank @Email @Size(max = 255) String email,
        @NotBlank String password, @Size(max = 128) String verificationTicket) {
    public SignupRequest(String email, String password) { this(email, password, null); }
}
