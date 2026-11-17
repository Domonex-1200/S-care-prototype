package com.scare.backend.domain.auth.mail;

import com.scare.backend.domain.auth.AuthService;
import java.time.Duration;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!mailpit-demo & !smtp")
public class ConsoleEmailCodeDelivery implements EmailCodeDelivery {
    @Override
    public void send(String email, String code, Duration lifetime) {}

    @Override
    public void afterCommit(String email, String code) {
        LoggerFactory.getLogger(AuthService.class).info("Email verification code for {}: {}", email, code);
    }
}
