package com.scare.backend.domain.auth.mail;

import java.time.Duration;

public interface EmailCodeDelivery {
    void send(String email, String code, Duration lifetime);

    default void sendPasswordRecovery(String email, String code, Duration lifetime) {
        throw new UnsupportedOperationException("Configure SMTP or Mailpit for password recovery");
    }

    // Local development output is deliberately deferred until the DB commit and lock release.
    default void afterCommit(String email, String code) {}
}
