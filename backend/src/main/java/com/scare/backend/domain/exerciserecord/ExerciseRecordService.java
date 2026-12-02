package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.dto.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.*;
import com.scare.backend.global.security.JwtPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import com.scare.backend.domain.exerciserecord.statistics.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.TreeMap;

@Service
@Transactional(readOnly = true)
public class ExerciseRecordService {
    private final ExerciseRecordRepository records;
    private final EntityManager em;
    private final JsonMapper mapper;
    private final RecordSaveClosureRepository closures;
    private final com.scare.backend.domain.posefeedback.PoseEvaluationRepository evaluations;
    public ExerciseRecordService(ExerciseRecordRepository records, EntityManager em, JsonMapper mapper,
                                 RecordSaveClosureRepository closures, com.scare.backend.domain.posefeedback.PoseEvaluationRepository evaluations) {
        this.records = records; this.em = em; this.mapper = mapper; this.closures = closures; this.evaluations = evaluations;
    }
    @Transactional
    public ExerciseRecordResponse create(JwtPrincipal principal, String candidateId, ExerciseRecordCreateRequest request) {
        validateCandidateId(candidateId);
        // Serialize writes per owner across application instances; unique constraint is the DB backstop.
        UserEntity user = currentUser(principal, true);
        if (closures.findByOwnerIdAndCandidateId(user.getId(), candidateId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "EXERCISE_RECORD_CANDIDATE_CLOSED",
                    "Candidate was finalized without saving.");
        }
        // Also protect non-HTTP callers (for example future routine item finalization).
        if (!request.isDurationValid() || !request.isSessionDetailsValid() || !request.isPoseMeasurementsValid()) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var existing = records.findByOwnerIdAndCandidateId(user.getId(), candidateId);
        if (existing.isPresent()) {
            var stored = mapper.readValue(existing.get().getPayload(), ExerciseRecordCreateRequest.class);
            if (!stored.equals(request)) {
                throw new ApiException(HttpStatus.CONFLICT, "EXERCISE_RECORD_IDEMPOTENCY_CONFLICT", "Candidate payload differs from saved record.");
            }
            return response(existing.get());
        }
        var saved = records.saveAndFlush(new ExerciseRecordEntity(user, candidateId, request.startedAt(), mapper.writeValueAsString(request)));
        if (com.scare.backend.domain.posefeedback.PoseEvaluationEntity.eligible(request))
            evaluations.saveAndFlush(new com.scare.backend.domain.posefeedback.PoseEvaluationEntity(saved.getId(), user.getId()));
        return response(saved);
    }
    public RecordSaveCandidateResponse candidate(JwtPrincipal principal, String candidateId) {
        validateCandidateId(candidateId);
        return candidateResult(currentUser(principal, false).getId(), candidateId);
    }
    @Transactional
    public RecordSaveCandidateResponse discard(JwtPrincipal principal, String candidateId) {
        validateCandidateId(candidateId);
        // Same lock/order as create, including when neither table has a candidate row yet.
        UserEntity user = currentUser(principal, true);
        var result = candidateResult(user.getId(), candidateId);
        if (result.status() != RecordSaveCandidateResponse.Status.OUTCOME_UNKNOWN) return result;
        var closure = closures.saveAndFlush(new RecordSaveClosureEntity(user, candidateId));
        return new RecordSaveCandidateResponse(candidateId, RecordSaveCandidateResponse.Status.NOT_SAVED_CONFIRMED,
                null, closure.getClosedAt());
    }
    private RecordSaveCandidateResponse candidateResult(Long ownerId, String candidateId) {
        // Negative terminal evidence takes precedence over a possibly stale absence read.
        var closure = closures.findByOwnerIdAndCandidateId(ownerId, candidateId);
        if (closure.isPresent()) return new RecordSaveCandidateResponse(candidateId,
                RecordSaveCandidateResponse.Status.NOT_SAVED_CONFIRMED, null, closure.get().getClosedAt());
        var record = records.findByOwnerIdAndCandidateId(ownerId, candidateId);
        return record.map(r -> new RecordSaveCandidateResponse(candidateId, RecordSaveCandidateResponse.Status.SAVED,
                        r.getId(), null))
                .orElseGet(() -> new RecordSaveCandidateResponse(candidateId,
                        RecordSaveCandidateResponse.Status.OUTCOME_UNKNOWN, null, null));
    }
    private static void validateCandidateId(String candidateId) {
        if (candidateId == null || !candidateId.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new ApiException(ErrorCode.VALIDATION_ERROR);
    }
    public ExerciseRecordResponse detail(JwtPrincipal principal, long id) {
        Long owner = currentUser(principal, false).getId();
        return response(records.findByIdAndOwnerId(id, owner).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "EXERCISE_RECORD_NOT_FOUND", "Exercise record not found.")));
    }
    public ExerciseRecordPage list(JwtPrincipal principal, int page, int size) {
        return list(principal, page, size, null);
    }
    public ExerciseRecordPage list(JwtPrincipal principal, int page, int size, RecordDateRange range) {
        return list(principal, page, size, range, false);
    }
    public ExerciseRecordPage list(JwtPrincipal principal, int page, int size, RecordDateRange range, boolean includePoseTrend) {
        Long owner = currentUser(principal, false).getId();
        if (page < 0 || size < 1 || size > 100) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "startedAt", "id"));
        var result = range == null ? records.findByOwnerId(owner, pageable)
                : records.findByOwnerIdAndStartedAtGreaterThanEqualAndStartedAtLessThan(owner, range.startInclusive(), range.endExclusive(), pageable);
        return new ExerciseRecordPage(result.getContent().stream().map(entity -> response(entity, false, includePoseTrend)).toList(), page, size, result.getTotalElements(), result.getTotalPages());
    }
    public ExerciseRecordCalendar calendar(JwtPrincipal principal, RecordDateRange range) {
        Long owner = currentUser(principal, false).getId();
        var days = new TreeMap<LocalDate, Long>();
        try (var starts = records.streamCalendar(owner, range.startInclusive(), range.endExclusive())) {
            starts.forEach(start -> days.merge(start.atZone(range.timezone()).toLocalDate(), 1L, Math::addExact));
        }
        return new ExerciseRecordCalendar(YearMonth.from(range.startDate()).toString(), range.timezone().getId(),
                days.entrySet().stream().map(entry -> new ExerciseRecordCalendar.Day(entry.getKey(), entry.getValue())).toList());
    }
    public ExerciseRecordMonthlySummary monthlySummary(JwtPrincipal principal, RecordDateRange range) {
        Long owner = currentUser(principal, false).getId();
        var totals = new MonthlyRecordTotals(range.timezone());
        try (var rows = records.streamSummary(owner, range.startInclusive(), range.endExclusive())) {
            rows.forEach(row -> totals.add(row.getStartedAt(), mapper.readValue(row.getPayload(), ExerciseRecordCreateRequest.class)));
        }
        return new ExerciseRecordMonthlySummary(YearMonth.from(range.startDate()).toString(), range.timezone().getId(), totals.result());
    }
    private UserEntity currentUser(JwtPrincipal principal, boolean lock) {
        if (principal == null || principal.userId() == null) throw new ApiException(ErrorCode.AUTH_REQUIRED);
        UserEntity user = lock ? em.find(UserEntity.class, principal.userId(), LockModeType.PESSIMISTIC_WRITE)
                : em.find(UserEntity.class, principal.userId());
        if (user == null) throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        if (user.getStatus() == UserStatus.WITHDRAWN) throw new ApiException(ErrorCode.USER_WITHDRAWN);
        return user;
    }
    private ExerciseRecordResponse response(ExerciseRecordEntity entity) {
        return response(entity, true, false);
    }
    private ExerciseRecordResponse response(ExerciseRecordEntity entity, boolean includeMeasurements, boolean includePoseTrend) {
        var r = mapper.readValue(entity.getPayload(), ExerciseRecordCreateRequest.class);
        return new ExerciseRecordResponse(entity.getId(), r.exerciseType(), r.startedAt(), r.endedAt(), r.durationMs(),
                r.repetitionCount(), r.holdDurationMs(), r.score(), r.feedbackCodes(), entity.getCreatedAt(), r.sessionDetails(),
                includeMeasurements ? r.poseMeasurements() : null,
                includePoseTrend ? com.scare.backend.domain.posefeedback.ReferencePoseAnalysis.trend(r) : null);
    }
}
