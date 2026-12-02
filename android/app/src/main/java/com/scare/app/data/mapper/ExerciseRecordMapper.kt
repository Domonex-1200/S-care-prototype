package com.scare.app.data.mapper

import com.scare.app.analysis.common.ExerciseSessionSummary
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.remote.*
import com.google.gson.JsonParser
import com.scare.app.presentation.exercise.plank.PlankSessionOutcome
import com.scare.app.session.WorkoutSaveCandidate
import com.scare.app.session.WorkoutSessionOutcome
import java.time.Instant
import java.util.UUID

/** Owns a frozen payload and stable id, independently of a disposable exercise owner. */
class RecordSaveSnapshot private constructor(
    val candidateId: String,
    request: ExerciseRecordCreateRequest,
    val poseMeasurementsJson: String?,
    poseViewJson: String? = null
) {
    private val frozenRequest = request.copy(
        poseMeasurements = poseMeasurementsJson?.let { JsonParser.parseString(it).asJsonObject },
        poseViewMeasurements = poseViewJson?.let { JsonParser.parseString(it).asJsonObject })
    val request: ExerciseRecordCreateRequest
        get() = if (frozenRequest.poseMeasurements == null && frozenRequest.poseViewMeasurements == null) frozenRequest
            else frozenRequest.copy(poseMeasurements = frozenRequest.poseMeasurements?.deepCopy(),
                poseViewMeasurements = frozenRequest.poseViewMeasurements?.deepCopy())
    companion object {
        internal fun restore(candidateId: String, request: ExerciseRecordCreateRequest) =
            RecordSaveSnapshot(candidateId, request, request.poseMeasurements?.toString(), request.poseViewMeasurements?.toString())
        fun from(candidate: WorkoutSaveCandidate) = RecordSaveSnapshot(candidate.candidateId,
            ExerciseRecordMapper.request(candidate.toSummary()).copy(sessionDetails = repetitionDetails(
                candidate.goal.setCount, candidate.goal.repetitionsPerSet, candidate.completedSetRepetitions,
                candidate.currentSetRepetitions, "PARTIAL_RECORD_SAVED", candidate.timing)),
            PoseMeasurementExport.repetitions(candidate.goal.exerciseType, candidate.poseMeasurements),
            PoseMeasurementExport.repetitions(candidate.goal.exerciseType, candidate.poseMeasurements, viewAware = true))
        fun from(outcome: WorkoutSessionOutcome, id: () -> String = { UUID.randomUUID().toString() }): RecordSaveSnapshot {
            val summary = requireNotNull(outcome.toSummary()) { "Discarded progress is not a record" }
            return RecordSaveSnapshot(outcome.candidateId ?: id(), ExerciseRecordMapper.request(summary).copy(
                sessionDetails = repetitionDetails(outcome.goal.setCount, outcome.goal.repetitionsPerSet,
                    outcome.completedSetRepetitions, outcome.currentSetRepetitions,
                    if (outcome.reason == com.scare.app.session.WorkoutEndReason.REST_EXIT) "PARTIAL_RECORD_SAVED"
                    else outcome.reason.name, outcome.timing)),
                PoseMeasurementExport.repetitions(outcome.goal.exerciseType, outcome.poseMeasurements),
                PoseMeasurementExport.repetitions(outcome.goal.exerciseType, outcome.poseMeasurements, viewAware = true))
        }
        fun from(outcome: PlankSessionOutcome, id: () -> String = { UUID.randomUUID().toString() }) =
            RecordSaveSnapshot(id(), ExerciseRecordMapper.request(ExerciseSessionSummary(
                ExerciseType.PLANK, outcome.startedAt, outcome.endedAt, outcome.durationMs,
                null, outcome.acceptedHoldDurationMs, null, emptyList())).copy(sessionDetails =
                ExerciseSessionDetailsDto(1, RecordGoalDto(outcome.config.goal.setCount, null,
                    outcome.config.goal.holdDurationMsPerSet),
                    outcome.completedSetHoldDurations.mapIndexed { index, ms ->
                        RecordSetDto(index + 1, "COMPLETED", null, ms)
                    }, if (outcome.goalCompleted) "GOAL_COMPLETED" else "PARTIAL_RECORD_SAVED", outcome.timing)),
                PoseMeasurementExport.hold(outcome.poseMeasurements), PoseMeasurementExport.hold(outcome.poseMeasurements, viewAware = true))

        private fun repetitionDetails(setCount: Int, target: Int, completed: List<Int>, current: Int,
            reason: String, timing: com.scare.app.session.WorkoutPhaseTiming?) =
            ExerciseSessionDetailsDto(1, RecordGoalDto(setCount, target, null),
            buildList {
                completed.forEachIndexed { index, count -> add(RecordSetDto(index + 1, "COMPLETED", count, null)) }
                if (current > 0) add(RecordSetDto(completed.size + 1, "PARTIAL", current, null))
            }, reason, timing)
    }
    init { require(candidateId.matches(Regex("[A-Za-z0-9._:-]{1,128}"))) }
}

/** Server fields only: no invented timezone, set breakdown, status, or movement statistics. */
data class StoredExerciseRecord(val recordId: Long, val exerciseType: ExerciseType,
    val startedAt: Instant, val endedAt: Instant, val durationMs: Long,
    val repetitionCount: Int?, val holdDurationMs: Long?, val score: Int?,
    val feedbackCodes: List<String>?, val createdAt: Instant,
    val sessionDetails: ExerciseSessionDetailsDto? = null,
    val poseMeasurements: com.google.gson.JsonObject? = null,
    val poseTrend: com.scare.app.data.remote.PoseTrend? = null)

object ExerciseRecordMapper {
    fun request(summary: ExerciseSessionSummary): ExerciseRecordCreateRequest {
        require(summary.durationMs >= 0 && !summary.endedAt.isBefore(summary.startedAt))
        if (summary.exerciseType == ExerciseType.PLANK) {
            require(summary.repetitionCount == null && summary.holdDurationMs != null && summary.holdDurationMs >= 0)
        } else require(summary.holdDurationMs == null && summary.repetitionCount != null && summary.repetitionCount >= 0)
        // Final score/feedback aggregation is still undecided; do not export live analysis.
        return ExerciseRecordCreateRequest(summary.exerciseType.name, summary.startedAt.toString(),
            summary.endedAt.toString(), summary.durationMs, summary.repetitionCount, summary.holdDurationMs)
    }
    fun record(dto: ExerciseRecordResponse): StoredExerciseRecord {
        val type = ExerciseType.valueOf(dto.exerciseType)
        val start = Instant.parse(dto.startedAt)
        val end = Instant.parse(dto.endedAt)
        require(dto.recordId > 0 && dto.durationMs >= 0 && !end.isBefore(start))
        if (type == ExerciseType.PLANK) require(dto.repetitionCount == null && dto.holdDurationMs != null && dto.holdDurationMs >= 0)
        else require(dto.holdDurationMs == null && dto.repetitionCount != null && dto.repetitionCount >= 0)
        RecordDetailValidation.validate(dto)
        return StoredExerciseRecord(dto.recordId, type, start, end, dto.durationMs,
            dto.repetitionCount, dto.holdDurationMs, dto.score,
            dto.feedbackCodes?.let { java.util.Collections.unmodifiableList(it.toList()) }, Instant.parse(dto.createdAt),
            dto.sessionDetails, dto.poseMeasurements?.deepCopy(), dto.poseTrend)
    }
}
