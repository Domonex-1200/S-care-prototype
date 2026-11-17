package com.scare.backend.domain.posefeedback;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "ai_feedback_consents")
public class AiFeedbackConsent {
    @Id @Column(name = "owner_id") Long ownerId;
    @Column(nullable = false) boolean enabled;
    @Column(nullable = false) long generation;
    @Column(name = "policy_version", nullable = false, length = 80) String policyVersion;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
    protected AiFeedbackConsent() {}
    AiFeedbackConsent(long ownerId) {
        this.ownerId = ownerId; this.policyVersion = AiConsentService.POLICY_VERSION;
        this.updatedAt = Instant.now();
    }
}
