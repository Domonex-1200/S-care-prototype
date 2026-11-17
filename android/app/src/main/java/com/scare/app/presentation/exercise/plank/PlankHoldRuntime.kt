package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.session.HoldSetPoseMeasurement
import com.scare.app.session.PoseAngleRange
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.plank.PlankPhase
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutEventDisposition
import com.scare.app.session.WorkoutPreparationReason
import com.scare.app.session.WorkoutSessionProgress
import java.util.UUID
import java.util.Collections

/** Owns one analyzer and serializes camera input, analysis, and user transitions. */
class PlankHoldRuntime(private val clock: SessionClock, private val analyzer: PlankAnalyzer,
    private val config: PlankSessionConfig? = null, preparationDelayMs: Long? = null) {
    private val preparation = preparationDelayMs?.let { com.scare.app.session.PreparationWindow(it) }
    private var state = PlankSessionState(config = config)
    private val ownerId = UUID.randomUUID().toString()
    private var sequence = 0L
    private var segment = 0L
    private var lastInputTimestamp = -1L
    private var lastProcessedSequence = -1L
    private var lastProcessedTimestamp = -1L
    private var holdAnchor: Long? = null
    private var startedMonotonic: Long? = null
    private var lastMonotonic: Long? = null
    private var returnProgress: WorkoutSessionProgress? = null
    private var returnPreparation: WorkoutPreparationReason? = null
    private val pending = linkedMapOf<Long, PoseInputToken>()
    private var isClosed = false
    private val measuredSets = mutableListOf<HoldSetPoseMeasurement>()
    private val angleRanges = mutableMapOf<PoseAngle, PoseAngleRange>()
    private var measuredFrames = 0L

    @Synchronized
    fun snapshot(): PlankSessionState {
        if (!isClosed && isAnalyzing() && preparation?.isStale(clock.monotonicNowMs()) == true) {
            if (state.progress == WorkoutSessionProgress.MEASURING) prepare(WorkoutPreparationReason.ANALYSIS_RECOVERY)
            preparation.reset(); holdAnchor = null; pending.clear()
        }
        return state.copy(durationMs = elapsed(), readiness = preparation?.view?.copy(
            recovering = state.preparationReason == WorkoutPreparationReason.ANALYSIS_RECOVERY))
    }

    /** Capture before inference; never attach current ownership to a result on arrival. */
    @Synchronized
    fun captureInput(timestampMs: Long): PoseInputToken? {
        if (preparation != null) snapshot()
        if (isClosed || timestampMs < 0 || timestampMs <= lastInputTimestamp) return null
        val activeSegment = state.measurementSegmentId ?: return null
        lastInputTimestamp = timestampMs
        sequence = Math.addExact(sequence, 1)
        val token = PoseInputToken(ownerId, activeSegment, sequence, timestampMs)
        pending[sequence] = token
        while (pending.size > 64) pending.remove(pending.keys.first())
        return token
    }

    @Synchronized
    fun onFrame(frame: PoseFrame, token: PoseInputToken?): FrameAnalysisResult? {
        if (preparation != null) snapshot()
        if (isClosed || token == null || token.ownerId != ownerId ||
            token.timestampMs != frame.timestampMs || pending[token.sequenceNumber] != token ||
            token.measurementSegmentId != state.measurementSegmentId
        ) return null
        pending.remove(token.sequenceNumber)
        if (token.sequenceNumber <= lastProcessedSequence || frame.timestampMs <= lastProcessedTimestamp) return null
        lastProcessedSequence = token.sequenceNumber
        lastProcessedTimestamp = frame.timestampMs
        pending.entries.removeAll { it.key <= token.sequenceNumber }
        var sample: PoseAngleSample? = null
        val result = analyzer.analyze(frame) { sample = it }
        val valid = result.trackingStatus == PoseTrackingStatus.TRACKING &&
            result.phase == PlankPhase.HOLDING && result.feedback.none { it.severity == FeedbackSeverity.ERROR }
        val allowed = preparation?.observe(result.trackingStatus, valid,
            state.progress == WorkoutSessionProgress.PREPARING, clock.monotonicNowMs()) ?: true
        if (valid && allowed) {
            // The first valid frame of every segment/recovery is baseline only.
            val gap = holdAnchor?.let { frame.timestampMs - it } ?: 0L
            val maximumGap = config?.maxObservationGapMs ?: PlankSessionConfig.DEFAULT_MAX_OBSERVATION_GAP_MS
            val delta = if (gap <= maximumGap) gap else 0L
            val acceptedDelta = config?.goal?.let {
                minOf(delta, it.holdDurationMsPerSet - state.currentSetHoldDurationMs)
            } ?: delta
            state = state.copy(
                progress = WorkoutSessionProgress.MEASURING,
                preparationReason = null,
                currentSetHoldDurationMs = Math.addExact(state.currentSetHoldDurationMs, acceptedDelta),
                acceptedHoldDurationMs = Math.addExact(state.acceptedHoldDurationMs, acceptedDelta)
            )
            if (config != null) sample?.let { angles ->
                measuredFrames++
                angles.angles.forEach { (angle, value) ->
                    val previous = angleRanges[angle]
                    angleRanges[angle] = if (previous == null) PoseAngleRange(value, value)
                        else PoseAngleRange(minOf(previous.minDegrees, value), maxOf(previous.maxDegrees, value))
                }
            }
            holdAnchor = frame.timestampMs
            if (config != null && state.currentSetHoldDurationMs == config.goal.holdDurationMsPerSet) completeSet()
        } else {
            // Keep analysis active to show current feedback, but never bridge an invalid interval.
            holdAnchor = null
            if (preparation != null && !valid && state.progress == WorkoutSessionProgress.MEASURING)
                prepare(WorkoutPreparationReason.ANALYSIS_RECOVERY, resetPreparation = false)
        }
        return result
    }

    @Synchronized
    fun onUserEvent(event: WorkoutUserEvent): WorkoutEventDisposition {
        if (isClosed || state.progress == WorkoutSessionProgress.FINISHED) return WorkoutEventDisposition.IGNORED
        when (event) {
            WorkoutUserEvent.CAMERA_CHANGED -> {
                if (!isAnalyzing()) return WorkoutEventDisposition.IGNORED
                prepare(WorkoutPreparationReason.ANALYSIS_RECOVERY)
            }
            WorkoutUserEvent.START -> {
                if (state.progress != WorkoutSessionProgress.READY) return WorkoutEventDisposition.REJECTED
                startedMonotonic = readMonotonic()
                state = state.copy(sessionStatus = ExerciseSessionStatus.ACTIVE, startedAt = clock.utcNow())
                prepare(WorkoutPreparationReason.INITIAL)
            }
            WorkoutUserEvent.PAUSE -> {
                if (!isAnalyzing()) return WorkoutEventDisposition.REJECTED
                stopSegment()
                state = state.copy(progress = WorkoutSessionProgress.PAUSED, preparationReason = null)
            }
            WorkoutUserEvent.RESUME -> {
                if (state.progress != WorkoutSessionProgress.PAUSED) return WorkoutEventDisposition.REJECTED
                prepare(WorkoutPreparationReason.RESUME)
            }
            WorkoutUserEvent.REQUEST_EXIT -> {
                if (!isAnalyzing() && state.progress != WorkoutSessionProgress.PAUSED &&
                    state.progress != WorkoutSessionProgress.RESTING) return WorkoutEventDisposition.REJECTED
                returnProgress = state.progress
                returnPreparation = state.preparationReason
                stopSegment()
                state = state.copy(progress = WorkoutSessionProgress.EXIT_CONFIRMING, preparationReason = null)
            }
            WorkoutUserEvent.CONTINUE_WORKOUT -> {
                if (state.progress != WorkoutSessionProgress.EXIT_CONFIRMING) return WorkoutEventDisposition.REJECTED
                if (returnProgress == WorkoutSessionProgress.PAUSED || returnProgress == WorkoutSessionProgress.RESTING) {
                    state = state.copy(progress = checkNotNull(returnProgress))
                } else prepare(returnPreparation ?: WorkoutPreparationReason.RESUME)
                returnProgress = null
                returnPreparation = null
            }
            WorkoutUserEvent.REQUEST_DISCARD -> {
                if (state.progress != WorkoutSessionProgress.EXIT_CONFIRMING) return WorkoutEventDisposition.REJECTED
                state = state.copy(progress = WorkoutSessionProgress.DISCARD_CONFIRMING)
            }
            WorkoutUserEvent.CANCEL_DISCARD -> {
                if (state.progress != WorkoutSessionProgress.DISCARD_CONFIRMING) return WorkoutEventDisposition.REJECTED
                state = state.copy(progress = WorkoutSessionProgress.EXIT_CONFIRMING)
            }
            WorkoutUserEvent.CONFIRM_DISCARD -> {
                if (state.progress != WorkoutSessionProgress.DISCARD_CONFIRMING) return WorkoutEventDisposition.REJECTED
                val duration = elapsed()
                state = state.copy(progress = WorkoutSessionProgress.FINISHED,
                    sessionStatus = ExerciseSessionStatus.CANCELLED, endedAt = clock.utcNow(), durationMs = duration)
            }
            WorkoutUserEvent.START_NEXT_SET -> {
                if (config == null || state.progress != WorkoutSessionProgress.RESTING) return WorkoutEventDisposition.REJECTED
                state = state.copy(currentSetNumber = state.currentSetNumber + 1, currentSetHoldDurationMs = 0)
                prepare(WorkoutPreparationReason.NEXT_SET)
            }
            else -> return WorkoutEventDisposition.REJECTED // Plank partial save remains unsupported.
        }
        return WorkoutEventDisposition.APPLIED
    }

    @Synchronized
    fun close() {
        if (isClosed) return
        // Resource disposal is not a new session completion/background policy.
        state = snapshot()
        stopSegment()
        isClosed = true
        analyzer.reset()
    }

    private fun completeSet() {
        val sessionConfig = checkNotNull(config)
        measuredSets += HoldSetPoseMeasurement(
            state.currentSetNumber, state.currentSetHoldDurationMs, measuredFrames, angleRanges
        )
        angleRanges.clear()
        measuredFrames = 0
        val completed = Collections.unmodifiableList(state.completedSetHoldDurations + state.currentSetHoldDurationMs)
        stopSegment()
        state = state.copy(completedSetHoldDurations = completed, currentSetHoldDurationMs = 0)
        if (completed.size == sessionConfig.goal.setCount) {
            val duration = elapsed()
            val end = clock.utcNow()
            val outcome = PlankSessionOutcome(sessionConfig, completed, checkNotNull(state.startedAt), end, duration,
                measuredSets)
            state = state.copy(progress = WorkoutSessionProgress.FINISHED, sessionStatus = ExerciseSessionStatus.COMPLETED,
                preparationReason = null, endedAt = end, durationMs = duration, outcome = outcome)
        } else state = state.copy(progress = WorkoutSessionProgress.RESTING, preparationReason = null)
    }
    private fun isAnalyzing() = state.progress == WorkoutSessionProgress.PREPARING ||
        state.progress == WorkoutSessionProgress.MEASURING

    private fun prepare(reason: WorkoutPreparationReason, resetPreparation: Boolean = true) {
        if (resetPreparation) preparation?.reset()
        stopSegment()
        segment = Math.addExact(segment, 1)
        state = state.copy(progress = WorkoutSessionProgress.PREPARING, preparationReason = reason,
            measurementSegmentId = segment)
    }

    private fun stopSegment() {
        pending.clear()
        holdAnchor = null
        state = state.copy(measurementSegmentId = null)
    }

    private fun readMonotonic(): Long {
        val now = clock.monotonicNowMs()
        require(now >= 0 && (lastMonotonic == null || now >= lastMonotonic!!))
        lastMonotonic = now
        return now
    }

    private fun elapsed(): Long {
        val start = startedMonotonic ?: return 0
        if (isClosed || state.progress == WorkoutSessionProgress.FINISHED) return state.durationMs
        return readMonotonic() - start
    }
}
