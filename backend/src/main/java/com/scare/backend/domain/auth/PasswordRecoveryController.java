package com.scare.backend.domain.auth;

import com.scare.backend.domain.auth.dto.EmailSendCodeRequest;
import com.scare.backend.domain.user.PasswordPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth/password-recovery")
class PasswordRecoveryController {
    private final PasswordRecoveryService service;

    PasswordRecoveryController(PasswordRecoveryService service) { this.service = service; }

    @PostMapping("/send-code")
    ResponseEntity<Void> send(@Valid @RequestBody EmailSendCodeRequest request) {
        service.request(request.email());
        return ResponseEntity.noContent()
                .header("X-Code-Lifetime-Seconds", Long.toString(PasswordRecoveryService.LIFETIME.toSeconds()))
                .header("X-Resend-Cooldown-Seconds", Long.toString(PasswordRecoveryService.COOLDOWN.toSeconds()))
                .build();
    }

    @PostMapping("/verify-code")
    ResponseEntity<Void> verify(@Valid @RequestBody VerifyRequest request) {
        service.verify(request.email(), request.code());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/reset")
    ResponseEntity<Void> reset(@Valid @RequestBody ResetRequest request) {
        service.reset(request.email(), request.code(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    record VerifyRequest(@NotBlank @Email @Size(max = 255) String email,
                         @NotBlank @Pattern(regexp = "[0-9]{8}") String code) {
        @Override public String toString() { return "PasswordRecoveryVerifyRequest"; }
    }

    record ResetRequest(@NotBlank @Email @Size(max = 255) String email,
                        @NotBlank @Pattern(regexp = "[0-9]{8}") String code,
                        @NotBlank @Pattern(regexp = PasswordPolicy.NEW_PASSWORD_PATTERN,
                                message = PasswordPolicy.NEW_PASSWORD_MESSAGE) String newPassword) {
        @Override public String toString() { return "PasswordRecoveryResetRequest"; }
    }
}
