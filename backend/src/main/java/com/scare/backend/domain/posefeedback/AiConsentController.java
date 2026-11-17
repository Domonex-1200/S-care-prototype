package com.scare.backend.domain.posefeedback;

import com.scare.backend.global.security.JwtPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users/me/ai-feedback-consent")
public class AiConsentController {
    public record Update(@NotNull Boolean enabled, String policyVersion) {}
    private final AiConsentService service;
    public AiConsentController(AiConsentService service) { this.service = service; }
    @GetMapping public AiConsentService.Response get(@AuthenticationPrincipal JwtPrincipal principal) { return service.get(principal); }
    @PutMapping public AiConsentService.Response update(@AuthenticationPrincipal JwtPrincipal principal, @Valid @RequestBody Update request) {
        return service.update(principal, request.enabled(), request.policyVersion());
    }
}
