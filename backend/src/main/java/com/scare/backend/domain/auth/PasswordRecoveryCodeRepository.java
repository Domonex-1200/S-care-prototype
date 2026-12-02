package com.scare.backend.domain.auth;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;

interface PasswordRecoveryCodeRepository extends JpaRepository<PasswordRecoveryCode, String> {
    long countByIssuedAtAfter(Instant threshold);
    void deleteByIssuedAtBefore(Instant threshold);
}
