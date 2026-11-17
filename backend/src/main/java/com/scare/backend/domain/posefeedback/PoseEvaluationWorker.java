package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import jakarta.persistence.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;
import java.util.*;

@Service
public class PoseEvaluationWorker {
    private final PoseEvaluationRepository jobs;
    private final EntityManager em;
    private final JsonMapper mapper;
    private final TransactionTemplate tx;
    private final ObjectProvider<PoseAiFeedbackProvider> provider;
    private final boolean pilot;
    private final AiConsentService consents;
    private final TigrisSettings settings;
    private record Work(long id, long owner, String token, ExerciseRecordCreateRequest request, PilotPoseScorer.Result score, Long consentGeneration) {}
    public PoseEvaluationWorker(PoseEvaluationRepository jobs, EntityManager em, JsonMapper mapper,
            PlatformTransactionManager manager, ObjectProvider<PoseAiFeedbackProvider> provider, AiConsentService consents, TigrisSettings settings,
            @Value("${pose.evaluation.pilot-enabled:false}") boolean pilot) {
        this.jobs = jobs; this.em = em; this.mapper = mapper; this.tx = new TransactionTemplate(manager);
        this.provider = provider; this.pilot = pilot; this.consents = consents; this.settings = settings;
    }
    public void runBatch() {
        for (long id : jobs.pending(Instant.now(), PageRequest.of(0, 20))) {
            try { process(id); }
            catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(PoseEvaluationWorker.class)
                        .warn("Pose evaluation transaction failed; pending lease will be retried.");
            }
        }
    }
    public void process(long id) {
        Work work = tx.execute(status -> claim(id));
        if (work == null) return;
        AiPlusFeedback.Result result;
        try {
            var ai = provider.getIfAvailable();
            result = ai == null ? empty(AiPlusFeedback.State.NO_CONSENT)
                    : work.consentGeneration() == null ? ai.generate(work.owner(), work.request(), work.score())
                    : ai.generate(work.owner(), work.request(), work.score(), work.consentGeneration());
            if (result == null) result = empty(AiPlusFeedback.State.INVALID_RESPONSE);
        } catch (RuntimeException e) {
            result = empty(AiPlusFeedback.State.EXTERNAL_FAILURE);
        }
        AiPlusFeedback.Result finalResult = result;
        tx.executeWithoutResult(status -> {
            var user = em.find(UserEntity.class, work.owner(), LockModeType.PESSIMISTIC_WRITE);
            var row = jobs.lockById(id).orElse(null);
            if (row == null || !Objects.equals(row.leaseToken, work.token()) || !row.status.equals("RUNNING")) return;
            if (user == null || user.getStatus() == UserStatus.WITHDRAWN) {
                row.status = "CANCELLED"; row.resultJson = null; row.aiJson = null;
            } else if (work.consentGeneration() != null && (!consents.snapshot(work.owner()).enabled()
                    || consents.snapshot(work.owner()).generation() != work.consentGeneration())) {
                row.status = "CONSENT_REQUIRED"; row.aiJson = null;
            } else {
                row.aiJson = mapper.writeValueAsString(finalResult);
                if (finalResult.state() == AiPlusFeedback.State.EXTERNAL_FAILURE) {
                    // Keep score and bounded retry state durable, including across server restarts.
                    row.status = row.attempts < 3 ? "RUNNING" : "FAILED";
                    row.leaseUntil = row.attempts < 3 ? Instant.now().plusSeconds(5L * row.attempts) : null;
                } else {
                    row.status = work.consentGeneration() == null
                            ? (work.score().score() == null ? "INSUFFICIENT_MEASUREMENTS" : "READY")
                            : switch (finalResult.state()) {
                                case READY -> "READY";
                                case NO_CONSENT, STALE_CONSENT -> "CONSENT_REQUIRED";
                                case CONFIGURATION_ERROR -> "CONFIGURATION_REQUIRED";
                                case INSUFFICIENT_EVIDENCE -> "INSUFFICIENT_MEASUREMENTS";
                                default -> "FAILED";
                            };
                }
            }
            row.leaseToken = null;
            if (!row.status.equals("RUNNING")) row.leaseUntil = null;
        });
    }
    private Work claim(long id) {
        var owners = em.createQuery("select e.ownerId from PoseEvaluationEntity e where e.recordId = :id", Long.class)
                .setParameter("id", id).getResultList();
        if (owners.isEmpty()) return null;
        var user = em.find(UserEntity.class, owners.getFirst(), LockModeType.PESSIMISTIC_WRITE);
        var row = jobs.lockById(id).orElse(null);
        if (row == null || !(row.status.equals("QUEUED") || row.status.equals("RUNNING") && row.leaseUntil.isBefore(Instant.now()))) return null;
        if (user == null || user.getStatus() == UserStatus.WITHDRAWN) { row.status = "CANCELLED"; return null; }
        var ai = provider.getIfAvailable();
        boolean member = ai != null && ai.requiresConsent();
        var consent = member ? consents.snapshot(row.ownerId) : null;
        if (member && !consent.enabled()) { row.status = "CONSENT_REQUIRED"; row.aiJson = null; return null; }
        if (!pilot && !member) { row.status = "AWAITING_RULE_APPROVAL"; return null; }
        if (row.attempts >= 3) { row.status = "FAILED"; row.leaseToken = null; row.leaseUntil = null; return null; }
        var record = em.find(ExerciseRecordEntity.class, id);
        if (record == null) { row.status = "CANCELLED"; return null; }
        var request = mapper.readValue(record.getPayload(), ExerciseRecordCreateRequest.class);
        PilotPoseScorer.Result score;
        try {
            score = !pilot ? null : row.resultJson == null ? new PilotPoseScorer().evaluate(
                    PoseMeasurements.parse(request.poseMeasurements().toString(), request.exerciseType()), request.sessionDetails())
                    : mapper.readValue(row.resultJson, PilotPoseScorer.Result.class);
        } catch (IllegalArgumentException e) { row.status = "FAILED"; return null; }
        row.resultJson = score == null ? null : mapper.writeValueAsString(score);
        row.consentGeneration = member ? consent.generation() : null;
        row.aiModel = member ? settings.model() : null;
        row.aiPromptVersion = member ? MemberGptFeedback.PROMPT_VERSION : AiPlusFeedback.PROMPT_VERSION;
        if (row.aiRequestedAt == null) row.aiRequestedAt = Instant.now();
        row.status = "RUNNING"; row.leaseToken = UUID.randomUUID().toString();
        row.leaseUntil = Instant.now().plusSeconds(member ? settings.timeout.toSeconds() + 30 : 60); row.attempts++;
        return new Work(id, row.ownerId, row.leaseToken, request, score, row.consentGeneration);
    }
    private static AiPlusFeedback.Result empty(AiPlusFeedback.State state) {
        return new AiPlusFeedback.Result(state, "", List.of());
    }
}
