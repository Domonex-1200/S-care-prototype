package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.*;
import com.scare.backend.global.security.JwtPrincipal;
import jakarta.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

@Service
public class AiConsentService {
    public static final String POLICY_VERSION = "exercise-feedback-v1";
    public record Response(boolean enabled, long generation, String policyVersion, Instant updatedAt,
                           boolean available, String provider, String model) {}
    public record Snapshot(boolean enabled, long generation) {}
    private final EntityManager em;
    private final TigrisSettings settings;
    public AiConsentService(EntityManager em, TigrisSettings settings) { this.em = em; this.settings = settings; }
    @Transactional(readOnly = true)
    public Response get(JwtPrincipal principal) { active(principal, false); return response(em.find(AiFeedbackConsent.class, principal.userId())); }
    @Transactional
    public Response update(JwtPrincipal principal, boolean enabled, String policyVersion) {
        active(principal, true);
        if (enabled && !POLICY_VERSION.equals(policyVersion)) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var row = em.find(AiFeedbackConsent.class, principal.userId());
        if (row == null) { row = new AiFeedbackConsent(principal.userId()); em.persist(row); }
        if (row.enabled != enabled || !POLICY_VERSION.equals(row.policyVersion)) {
            row.enabled = enabled; row.generation++; row.policyVersion = POLICY_VERSION; row.updatedAt = Instant.now();
        }
        if (!enabled) {
            // Same owner -> consent -> job lock order as worker publication.
            em.createQuery("update PoseEvaluationEntity e set e.aiJson=null, e.status='CONSENT_REQUIRED', "
                    + "e.leaseToken=null, e.leaseUntil=null, e.attempts=0 where e.ownerId=:owner")
                    .setParameter("owner", principal.userId()).executeUpdate();
        }
        return response(row);
    }
    @Transactional(readOnly = true)
    public Snapshot snapshot(long owner) {
        var row = em.find(AiFeedbackConsent.class, owner);
        return row == null ? new Snapshot(false, 0) : new Snapshot(row.enabled && POLICY_VERSION.equals(row.policyVersion), row.generation);
    }
    private Response response(AiFeedbackConsent row) {
        return new Response(row != null && row.enabled && POLICY_VERSION.equals(row.policyVersion), row == null ? 0 : row.generation,
                POLICY_VERSION, row == null ? null : row.updatedAt, settings.available(), "TIGRIS", settings.model());
    }
    private void active(JwtPrincipal principal, boolean lock) {
        if (principal == null || principal.userId() == null) throw new ApiException(ErrorCode.AUTH_REQUIRED);
        var user = lock ? em.find(UserEntity.class, principal.userId(), LockModeType.PESSIMISTIC_WRITE) : em.find(UserEntity.class, principal.userId());
        if (user == null) throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        if (user.getStatus() == UserStatus.WITHDRAWN) throw new ApiException(ErrorCode.USER_WITHDRAWN);
    }
}
