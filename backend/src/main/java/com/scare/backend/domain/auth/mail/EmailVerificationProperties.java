package com.scare.backend.domain.auth.mail;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("scare.email-verification")
public record EmailVerificationProperties(
        @DefaultValue("5m") Duration codeLifetime,
        @DefaultValue("60s") Duration resendCooldown,
        @DefaultValue("false") boolean resendCooldownEnabled) {
    public EmailVerificationProperties {
        requirePositive("code-lifetime", codeLifetime);
        requirePositive("resend-cooldown", resendCooldown);
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("scare.email-verification." + name + " must be positive");
        }
    }
}
