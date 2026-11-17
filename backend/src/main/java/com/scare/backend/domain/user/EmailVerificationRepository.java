package com.scare.backend.domain.user;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmailVerificationRepository extends JpaRepository<EmailVerificationEntity, Long> {

    void deleteAllByEmail(String email);

    Optional<EmailVerificationEntity> findFirstByEmailOrderByExpiryDateDesc(String email);

    Optional<EmailVerificationEntity> findFirstByEmailOrderByIdDesc(String email);
}
