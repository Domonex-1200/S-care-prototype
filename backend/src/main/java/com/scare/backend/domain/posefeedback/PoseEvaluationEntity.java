package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.EndReason;
import jakarta.persistence.*;
import java.time.Instant;

/** One durable job/result per immutable record, committed atomically with record creation. */
@Entity
@Table(name = "pose_evaluations", indexes = @Index(name = "ix_pose_evaluation_queue", columnList = "status,lease_until"))
public class PoseEvaluationEntity {
    @Id @Column(name = "record_id") Long recordId;
    @Column(name = "owner_id", nullable = false) Long ownerId;
    @Column(nullable = false, length = 40) String status = "QUEUED";
    @Column(name = "lease_until") Instant leaseUntil;
    @Column(name = "lease_token", length = 36) String leaseToken;
    @Column(nullable = false) int attempts;
    @Column(name = "result_json", columnDefinition = "text") String resultJson;
    @Column(name = "ai_json", columnDefinition = "text") String aiJson;
    @Column(name = "consent_generation") Long consentGeneration;
    @Column(name = "ai_model", length = 80) String aiModel;
    @Column(name = "ai_prompt_version", length = 40) String aiPromptVersion;
    @Column(name = "ai_requested_at") Instant aiRequestedAt;
    protected PoseEvaluationEntity() {}
    public PoseEvaluationEntity(Long recordId, Long ownerId) { this.recordId = recordId; this.ownerId = ownerId; }
    public static boolean eligible(ExerciseRecordCreateRequest request) {
        return (request.poseMeasurements() != null || request.poseViewMeasurements() != null) && request.sessionDetails() != null
                && request.sessionDetails().endReason() == EndReason.GOAL_COMPLETED;
    }
}
