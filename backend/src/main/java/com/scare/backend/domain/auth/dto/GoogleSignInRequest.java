package com.scare.backend.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record GoogleSignInRequest(@NotBlank @Size(max = 8192) String idToken) {
    @Override public String toString() { return "GoogleSignInRequest[redacted]"; }
}
