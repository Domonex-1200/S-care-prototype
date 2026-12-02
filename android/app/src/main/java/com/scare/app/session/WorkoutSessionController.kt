package com.scare.app.session

import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.pushup.PushUpPhase
import com.scare.app.analysis.squat.SquatPhase
import java.time.Instant
import java.util.Collections
import java.util.UUID

/**
 * One controller per session, called on one serialized execution path alongside analysis.
 * No analyzer, platform clock, UI, persistence or network implementation is owned here.
 */
class WorkoutSessionController(
    private val goal: RepetitionWorkoutGoal,
    private val clock: SessionClock,
    private val newId: () -> String = { UUID.randomUUID().toString() }
) {
    private var sessionStatus = ExerciseSessionStatus.IDLE
    private val phaseTimer = WorkoutPhaseTimer()
    private var progress = WorkoutSessionProgress.READY
        set(value) {
            if (value != field) phaseTimer.transition(elapsedMs(), value)
            field = value
        }
    private var preparationReason: WorkoutPreparationReason? = null
    private var currentSetNumber = 1
    private var currentSetRepetitions = 0
    private val completedSets = mutableListOf<Int>()
    private var startedAt: Instant? = null
    private var startedMonotonicMs: Long? = null
    private var lastClockMs: Long? = null
    private var segmentSerial = 0L
    private var segmentId: Long? = null
    private var lastSequence: Long? = null
    private var lastTimestampMs: Long? = null
    private var lastAnalyzerCount: Int? = null
    private var pausedPreparationReason: WorkoutPreparationReason? = null
    private var returnPoint: ReturnPoint? = null
    private var candidate: WorkoutSaveCandidate? = null
    private var attempt: WorkoutSaveAttempt? = null
    private var outcome: WorkoutSessionOutcome? = null
    private var conflict: WorkoutSaveConflict? = null
    private val issuedIds = mutableSetOf<String>()

    // Retain final decisions even after a candidate is invalidated: a later contradictory
    // success must stop a resumed workout instead of being mistaken for an ordinary stale reply.
    private val requests = mutableMapOf<String, WorkoutSaveAttempt>()

    val state: WorkoutSessionState
        get() = WorkoutSessionState(
            goal = goal,
            sessionStatus = sessionStatus,
            progress = progress,
            preparationReason = preparationReason,
            currentSetNumber = currentSetNumber,
            currentSetRepetitions = currentSetRepetitions,
            completedSetRepetitions = immutableSets(),
            startedAt = startedAt,
            endedAt = outcome?.endedAt,
            durationMs = outcome?.durationMs ?: elapsedMs(),
            measurementSegmentId = segmentId,
            saveCandidate = candidate,
            saveAttempt = attempt,
            outcome = outcome,
            saveConflict = conflict,
            canSaveCompletedSetsOnExit = progress == WorkoutSessionProgress.EXIT_CONFIRMING &&
                returnPoint?.progress == WorkoutSessionProgress.RESTING
        )

    fun start(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.READY) return invalidState()
        val monotonicMs = clock.monotonicNowMs()
        require(monotonicMs >= 0) { "Monotonic clock must be nonnegative" }
        startedAt = clock.utcNow()
        startedMonotonicMs = monotonicMs
        lastClockMs = monotonicMs
        sessionStatus = ExerciseSessionStatus.ACTIVE
        prepare(WorkoutPreparationReason.INITIAL)
        return applied()
    }

    fun onAnalysis(input: WorkoutAnalysisResult): WorkoutTransition {
        if (progress != WorkoutSessionProgress.PREPARING &&
            progress != WorkoutSessionProgress.MEASURING
        ) return ignored()
        if (input.measurementSegmentId != segmentId) {
            return rejected(WorkoutRejection.STALE_SEGMENT)
        }
        val result = input.result
        val count = result.repetitionCount
        if (input.sequenceNumber < 0 || result.timestampMs < 0 ||
            result.exerciseType != goal.exerciseType || count == null || count < 0 ||
            result.holdDurationMs != null
        ) return rejected(WorkoutRejection.INVALID_ANALYSIS)

        val previousSequence = lastSequence
        val previousTimestamp = lastTimestampMs
        if ((previousSequence != null && input.sequenceNumber <= previousSequence) ||
            (previousTimestamp != null && result.timestampMs <= previousTimestamp)
        ) return rejected(WorkoutRejection.INVALID_ORDER)

        val previousCount = lastAnalyzerCount
        if (previousCount != null && (count < previousCount ||
                (previousSequence != null &&
                    count.toLong() - previousCount > input.sequenceNumber - previousSequence))
        ) {
            prepare(preparationReason ?: WorkoutPreparationReason.ANALYSIS_RECOVERY)
            return rejected(WorkoutRejection.COUNTER_DISCONTINUITY)
        }

        // A tracking-failure call preserves the analyzer count. With delivery gaps it can
        // still carry repetitions completed by earlier, undelivered TRACKING calls.
        if (previousCount != null && previousSequence != null &&
            result.trackingStatus != PoseTrackingStatus.TRACKING &&
            count.toLong() - previousCount > input.sequenceNumber - previousSequence - 1
        ) {
            prepare(preparationReason ?: WorkoutPreparationReason.ANALYSIS_RECOVERY)
            return rejected(WorkoutRejection.INVALID_ANALYSIS)
        }

        lastSequence = input.sequenceNumber
        lastTimestampMs = result.timestampMs
        lastAnalyzerCount = count

        if (progress == WorkoutSessionProgress.PREPARING) {
            val evidence = input.topEvidence
            if (result.trackingStatus == PoseTrackingStatus.TRACKING && isTopPhase(input) &&
                evidence != null && evidence.measurementSegmentId == segmentId &&
                evidence.sequenceNumber == input.sequenceNumber &&
                evidence.timestampMs == result.timestampMs &&
                evidence.exerciseType == goal.exerciseType
            ) {
                progress = WorkoutSessionProgress.MEASURING
                preparationReason = null
            }
            // All preparation counts, including completion of an old partial rep, are baseline only.
            return applied()
        }

        val increase = count - checkNotNull(previousCount)
        currentSetRepetitions += minOf(increase, goal.repetitionsPerSet - currentSetRepetitions)
        if (currentSetRepetitions < goal.repetitionsPerSet) return applied()

        completedSets.add(currentSetRepetitions)
        currentSetRepetitions = 0
        closeSegment()
        val completedSet = currentSetNumber
        if (completedSets.size == goal.setCount) {
            finish(WorkoutEndReason.GOAL_COMPLETED)
            return WorkoutTransition(
                WorkoutEventDisposition.APPLIED,
                completedSetNumber = completedSet,
                outcome = outcome
            )
        }
        progress = WorkoutSessionProgress.RESTING
        return WorkoutTransition(WorkoutEventDisposition.APPLIED, completedSetNumber = completedSet)
    }

    fun pause(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.MEASURING &&
            progress != WorkoutSessionProgress.PREPARING
        ) return invalidState()
        pausedPreparationReason = preparationReason
        closeSegment()
        progress = WorkoutSessionProgress.PAUSED
        preparationReason = null
        return applied()
    }

    /** Camera recovery keeps accepted reps but invalidates all old asynchronous input. */
    fun recoverTracking(): WorkoutTransition {
        if (progress !in setOf(WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.MEASURING)) return ignored()
        prepare(preparationReason ?: WorkoutPreparationReason.ANALYSIS_RECOVERY)
        return applied()
    }

    fun resume(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.PAUSED) return invalidState()
        prepare(pausedPreparationReason ?: WorkoutPreparationReason.RESUME)
        pausedPreparationReason = null
        return applied()
    }

    fun startNextSet(automatic: Boolean = false): WorkoutTransition {
        if (progress != WorkoutSessionProgress.RESTING) return invalidState()
        currentSetNumber = completedSets.size + 1
        prepare(if (automatic) WorkoutPreparationReason.AUTOMATIC_NEXT_SET else WorkoutPreparationReason.NEXT_SET)
        return applied()
    }

    fun requestExit(): WorkoutTransition {
        if (progress !in setOf(
                WorkoutSessionProgress.MEASURING, WorkoutSessionProgress.PREPARING,
                WorkoutSessionProgress.PAUSED, WorkoutSessionProgress.RESTING
            )
        ) return invalidState()
        returnPoint = ReturnPoint(progress, preparationReason)
        closeSegment()
        preparationReason = null
        progress = WorkoutSessionProgress.EXIT_CONFIRMING
        return applied()
    }

    fun continueWorkout(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.EXIT_CONFIRMING) return invalidState()
        restoreWorkout(WorkoutPreparationReason.RESUME)
        return applied()
    }

    fun requestDiscard(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.EXIT_CONFIRMING) return invalidState()
        progress = WorkoutSessionProgress.DISCARD_CONFIRMING
        return applied()
    }

    fun cancelDiscard(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.DISCARD_CONFIRMING) return invalidState()
        progress = WorkoutSessionProgress.EXIT_CONFIRMING
        return applied()
    }

    fun confirmDiscard(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.DISCARD_CONFIRMING) return invalidState()
        finish(WorkoutEndReason.RECORD_DISCARDED)
        return WorkoutTransition(WorkoutEventDisposition.APPLIED, outcome = outcome)
    }

    fun confirmRestExit(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.EXIT_CONFIRMING || returnPoint?.progress != WorkoutSessionProgress.RESTING)
            return invalidState()
        finish(WorkoutEndReason.REST_EXIT)
        return WorkoutTransition(WorkoutEventDisposition.APPLIED, outcome = outcome)
    }

    fun saveAndExit(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.EXIT_CONFIRMING) return invalidState()
        val candidateId = issueId()
        val requestId = issueId()
        val duration = elapsedMs()
        candidate = WorkoutSaveCandidate(
            candidateId = candidateId,
            goal = goal,
            currentSetNumber = currentSetNumber,
            completedSetRepetitions = immutableSets(),
            currentSetRepetitions = currentSetRepetitions,
            startedAt = checkNotNull(startedAt),
            endedAt = clock.utcNow(),
            durationMs = duration,
            timing = phaseTimer.snapshot(duration)
        )
        beginSave(candidateId, requestId)
        return applied()
    }

    fun retrySave(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE) return invalidState()
        beginSave(checkNotNull(candidate).candidateId, issueId())
        return applied()
    }

    /** A transport may safely retry/resolve this same request; no new identity is allocated. */
    fun retryUnknownSave(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.SAVE_PENDING ||
            attempt?.status != WorkoutSaveStatus.OUTCOME_UNKNOWN
        ) return invalidState()
        val current = checkNotNull(attempt)
        beginSave(current.candidateId, current.requestId)
        return applied()
    }

    fun returnToWorkout(): WorkoutTransition {
        if (progress != WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE) return invalidState()
        candidate = null
        attempt = null
        restoreWorkout(WorkoutPreparationReason.SAVE_RETURN)
        return applied()
    }

    /** Only a future adapter with server guarantees may assert NOT_SAVED_CONFIRMED. */
    fun onSaveResult(
        candidateId: String,
        requestId: String,
        status: WorkoutSaveStatus
    ): WorkoutTransition {
        if (conflict != null) return rejected(WorkoutRejection.SAVE_RESULT_CONFLICT)
        val known = requests[requestId] ?: return ignored()
        if (known.candidateId != candidateId) return ignored()
        if (isFinalSaveStatus(known.status)) {
            if (isFinalSaveStatus(status) && status != known.status) {
                conflict = WorkoutSaveConflict(candidateId, requestId, known.status, status)
                closeSegment()
                preparationReason = null
                progress = WorkoutSessionProgress.CONTRACT_VIOLATION
                return rejected(WorkoutRejection.SAVE_RESULT_CONFLICT)
            }
            return ignored()
        }
        val currentAttempt = attempt
        if (progress != WorkoutSessionProgress.SAVE_PENDING ||
            currentAttempt?.requestId != requestId || candidate?.candidateId != candidateId
        ) return ignored()
        if (status == currentAttempt.status) return ignored()
        val updated = known.copy(status = status)
        attempt = updated
        requests[requestId] = updated
        when (status) {
            WorkoutSaveStatus.SAVED -> {
                finish(WorkoutEndReason.PARTIAL_RECORD_SAVED, checkNotNull(candidate), requestId)
                return WorkoutTransition(WorkoutEventDisposition.APPLIED, outcome = outcome)
            }
            WorkoutSaveStatus.NOT_SAVED_CONFIRMED -> {
                progress = WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE
            }
            WorkoutSaveStatus.IN_FLIGHT, WorkoutSaveStatus.OUTCOME_UNKNOWN -> Unit
        }
        return applied()
    }

    private fun prepare(reason: WorkoutPreparationReason) {
        closeSegment()
        segmentSerial = Math.addExact(segmentSerial, 1)
        segmentId = segmentSerial
        preparationReason = reason
        progress = WorkoutSessionProgress.PREPARING
    }

    private fun closeSegment() {
        segmentId = null
        lastSequence = null
        lastTimestampMs = null
        lastAnalyzerCount = null
    }

    private fun restoreWorkout(measuringReason: WorkoutPreparationReason) {
        val point = checkNotNull(returnPoint)
        returnPoint = null
        when (point.progress) {
            WorkoutSessionProgress.MEASURING -> prepare(measuringReason)
            WorkoutSessionProgress.PREPARING -> prepare(checkNotNull(point.preparationReason))
            WorkoutSessionProgress.PAUSED, WorkoutSessionProgress.RESTING -> {
                progress = point.progress
            }
            else -> error("Invalid workout return point")
        }
    }

    private fun beginSave(candidateId: String, requestId: String) {
        val next = WorkoutSaveAttempt(candidateId, requestId, WorkoutSaveStatus.IN_FLIGHT)
        attempt = next
        requests[requestId] = next
        progress = WorkoutSessionProgress.SAVE_PENDING
    }

    private fun finish(
        reason: WorkoutEndReason,
        saved: WorkoutSaveCandidate? = null,
        savedRequestId: String? = null
    ) {
        val duration = saved?.durationMs ?: elapsedMs()
        outcome = WorkoutSessionOutcome(
            reason = reason,
            goal = goal,
            currentSetNumber = currentSetNumber,
            completedSetRepetitions = saved?.completedSetRepetitions ?: immutableSets(),
            currentSetRepetitions = saved?.currentSetRepetitions ?: currentSetRepetitions,
            startedAt = checkNotNull(startedAt),
            endedAt = saved?.endedAt ?: clock.utcNow(),
            durationMs = duration,
            timing = saved?.timing ?: phaseTimer.snapshot(duration),
            candidateId = saved?.candidateId,
            savedRequestId = savedRequestId
        )
        sessionStatus = if (reason == WorkoutEndReason.GOAL_COMPLETED) {
            ExerciseSessionStatus.COMPLETED
        } else {
            ExerciseSessionStatus.CANCELLED
        }
        closeSegment()
        preparationReason = null
        returnPoint = null
        progress = WorkoutSessionProgress.FINISHED
    }

    private fun elapsedMs(): Long {
        val start = startedMonotonicMs ?: return 0
        val now = clock.monotonicNowMs()
        check(now >= checkNotNull(lastClockMs)) { "Monotonic clock moved backwards" }
        lastClockMs = now
        return now - start
    }

    private fun issueId(): String {
        val id = newId()
        require(id.isNotBlank() && issuedIds.add(id)) { "IDs must be nonblank and unique per session" }
        return id
    }

    private fun immutableSets(): List<Int> = Collections.unmodifiableList(ArrayList(completedSets))

    private fun isTopPhase(input: WorkoutAnalysisResult): Boolean = when (goal.exerciseType) {
        ExerciseType.SQUAT -> input.result.phase == SquatPhase.TOP
        ExerciseType.LUNGE -> input.result.phase == LungePhase.TOP
        ExerciseType.PUSH_UP -> input.result.phase == PushUpPhase.TOP
        ExerciseType.PLANK -> false
    }

    private fun isFinalSaveStatus(status: WorkoutSaveStatus): Boolean =
        status == WorkoutSaveStatus.SAVED || status == WorkoutSaveStatus.NOT_SAVED_CONFIRMED

    private fun invalidState(): WorkoutTransition =
        if (progress == WorkoutSessionProgress.FINISHED) ignored()
        else rejected(WorkoutRejection.INVALID_STATE)

    private fun applied() = WorkoutTransition(WorkoutEventDisposition.APPLIED)

    private fun ignored() = WorkoutTransition(WorkoutEventDisposition.IGNORED)

    private fun rejected(reason: WorkoutRejection) =
        WorkoutTransition(WorkoutEventDisposition.REJECTED, rejection = reason)

    private data class ReturnPoint(
        val progress: WorkoutSessionProgress,
        val preparationReason: WorkoutPreparationReason?
    )
}
