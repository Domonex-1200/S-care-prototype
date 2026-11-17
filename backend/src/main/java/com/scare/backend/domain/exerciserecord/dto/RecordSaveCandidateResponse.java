package com.scare.backend.domain.exerciserecord.dto;

import java.time.Instant;

/** Proposed additive protocol; absence is uncertainty, never a negative terminal result. */
public record RecordSaveCandidateResponse(String candidateId, Status status, Long recordId, Instant closedAt) {
    public enum Status { SAVED, OUTCOME_UNKNOWN, NOT_SAVED_CONFIRMED }
}
