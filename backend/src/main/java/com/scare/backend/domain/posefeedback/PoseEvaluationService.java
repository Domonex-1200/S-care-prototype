package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.UserEntity;
import com.scare.backend.global.security.JwtPrincipal;
import com.scare.backend.global.error.ApiException;
import jakarta.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;

@Service
public class PoseEvaluationService {
    private final ExerciseRecordService records;
    private final ExerciseRecordRepository repository;
    private final PoseEvaluationRepository evaluations;
    private final JsonMapper mapper;
    private final EntityManager em;
    private final AiConsentService consents;
    private final TigrisSettings settings;
    public PoseEvaluationService(ExerciseRecordService records, ExerciseRecordRepository repository,
            PoseEvaluationRepository evaluations, JsonMapper mapper, EntityManager em, AiConsentService consents, TigrisSettings settings) {
        this.records = records; this.repository = repository; this.evaluations = evaluations; this.mapper = mapper; this.em = em;
        this.consents = consents; this.settings = settings;
    }
    @Transactional
    public PoseEvaluationResponse request(JwtPrincipal principal, long recordId) {
        var current = get(principal, recordId); // Owner lock held for the whole transaction.
        if (current.evaluationStatus().equals("NOT_APPLICABLE")) return current;
        var consent = consents.snapshot(principal.userId());
        if (!consent.enabled()) throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "AI_CONSENT_REQUIRED", "External AI consent is required.");
        if (!settings.available()) throw new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "AIPLUS_NOT_CONFIGURED", "AI feedback is not configured.");
        var row = evaluations.lockById(recordId).orElseThrow();
        boolean oldMemberFeedback = settings.memberMode && row.aiPromptVersion != null
                && row.aiPromptVersion.startsWith("member-pose-ko-")
                && !row.aiPromptVersion.equals(MemberGptFeedback.PROMPT_VERSION);
        if (row.status.equals("READY") && !oldMemberFeedback || row.status.equals("QUEUED") || row.status.equals("RUNNING"))
            return current;
        if (row.status.equals("FAILED") && row.aiRequestedAt != null && row.aiRequestedAt.plusSeconds(300).isAfter(java.time.Instant.now()))
            throw new ApiException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, "AI_RETRY_TOO_SOON", "Please wait before requesting another AI feedback attempt.");
        row.status = "QUEUED"; row.attempts = 0; row.aiJson = null; row.leaseToken = null; row.leaseUntil = null;
        row.consentGeneration = consent.generation(); row.aiRequestedAt = java.time.Instant.now();
        return get(principal, recordId);
    }
    @Transactional
    public PoseEvaluationResponse get(JwtPrincipal principal, long recordId) {
        return get(principal, recordId, false);
    }
    @Transactional
    public PoseEvaluationResponse get(JwtPrincipal principal, long recordId, boolean includeAnalysis) {
        // Same owner lock/order as POST: serializes historical first-read registration across servers.
        if (principal != null && principal.userId() != null)
            em.find(UserEntity.class, principal.userId(), LockModeType.PESSIMISTIC_WRITE);
        records.detail(principal, recordId); // Reuses active account, JWT and owner/404 semantics.
        var existing = evaluations.findById(recordId);
        if (existing.isEmpty()) {
            var request = mapper.readValue(repository.findById(recordId).orElseThrow().getPayload(), ExerciseRecordCreateRequest.class);
            if (!PoseEvaluationEntity.eligible(request))
                return new PoseEvaluationResponse(recordId, "NOT_APPLICABLE", null, null, null, List.of(),
                        "NOT_APPLICABLE", null, "측정값이 없거나 정상 완료한 운동이 아니에요.", List.of(), null, List.of());
            existing = java.util.Optional.of(evaluations.saveAndFlush(new PoseEvaluationEntity(recordId, principal.userId())));
        }
        var row = existing.orElseThrow();
        var score = row.resultJson == null ? null : mapper.readValue(row.resultJson, PilotPoseScorer.Result.class);
        boolean outdatedAdvice = false;
        if (includeAnalysis) {
            var record = mapper.readValue(repository.findById(recordId).orElseThrow().getPayload(), ExerciseRecordCreateRequest.class);
            score = ReferencePoseAnalysis.evaluate(record);
            outdatedAdvice = PilotPoseScorer.usesRevisedEvidence(record.exerciseType()) && row.aiJson != null
                    && row.aiPromptVersion != null && row.aiPromptVersion.startsWith("member-pose-ko-")
                    && !MemberGptFeedback.PROMPT_VERSION.equals(row.aiPromptVersion);
        }
        var ai = row.aiJson == null || outdatedAdvice ? null : mapper.readValue(row.aiJson, AiPlusFeedback.Result.class);
        return new PoseEvaluationResponse(recordId, row.status, score == null ? null : score.rubricVersion(), score == null ? "NOT_SCORED" : score.approval(),
                score == null ? null : score.score(), score == null ? List.of() : score.sets(),
                outdatedAdvice ? "NOT_REQUESTED" : ai == null ? (switch (row.status) {
                    case "AWAITING_RULE_APPROVAL" -> "NOT_REQUESTED";
                    case "CONSENT_REQUIRED" -> "NO_CONSENT";
                    case "CONFIGURATION_REQUIRED" -> "CONFIGURATION_ERROR";
                    case "FAILED", "CANCELLED" -> row.status;
                    default -> "PENDING";
                }) : ai.state().name(), row.aiPromptVersion == null ? AiPlusFeedback.PROMPT_VERSION : row.aiPromptVersion,
                ai == null ? "" : ai.summary(), ai == null ? List.of() : ai.feedback(), row.aiModel,
                score == null || score.viewScores() == null ? List.of() : score.viewScores());
    }
}
