package com.scare.backend.domain.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "password_recovery_codes")
class PasswordRecoveryCode {
    @Id @Column(length = 64)
    String emailKey;
    @Column(nullable = false, length = 60)
    String codeHash;
    @Column(nullable = false)
    Instant issuedAt;
    @Column(nullable = false)
    int failedAttempts;
    @Column(nullable = false)
    boolean consumed;

    protected PasswordRecoveryCode() {}

    PasswordRecoveryCode(String emailKey, String codeHash, Instant issuedAt) {
        this.emailKey = emailKey;
        this.codeHash = codeHash;
        this.issuedAt = issuedAt;
    }
}
