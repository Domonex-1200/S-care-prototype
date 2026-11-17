package com.scare.backend.domain.user;

import com.scare.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "email_verifications")
public class EmailVerificationEntity extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false)
    private String verificationCode;

    @Column(nullable = false)
    private Instant expiryDate;

    @Column(nullable = false)
    private Boolean verified = false;

    @Column(nullable = false)
    private int failedAttempts;

    @Column(length = 64)
    private String verificationTicketHash;

    protected EmailVerificationEntity() {
    }

    public EmailVerificationEntity(String email, String verificationCode, Instant expiryDate) {
        this.email = email;
        this.verificationCode = verificationCode;
        this.expiryDate = expiryDate;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getVerificationCode() {
        return verificationCode;
    }

    public Instant getExpiryDate() {
        return expiryDate;
    }

    public Boolean getVerified() {
        return verified;
    }

    public void verify() {
        verified = true;
    }

    public void verify(String ticketHash) { verify(); verificationTicketHash = ticketHash; }
    public int getFailedAttempts() { return failedAttempts; }
    public void failAttempt() { failedAttempts++; }
    public String getVerificationTicketHash() { return verificationTicketHash; }
}
