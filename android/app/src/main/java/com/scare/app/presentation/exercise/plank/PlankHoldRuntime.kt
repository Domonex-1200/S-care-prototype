package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.CameraViewMonitor
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityThresholds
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
import com.scare.app.presentation.exercise.session.WorkoutDiagnostics
import com.scare.app.presentation.exercise.session.WorkoutDiagnosticSnapshot
import com.scare.app.presentation.exercise.session.RecoveryTrigger
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutEventDisposition
import com.scare.app.session.WorkoutPreparationReason
import com.scare.app.session.usesRecoveryCountdown
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.session.WorkoutPhaseTimer
import com.scare.app.session.withObservedActivity
import java.util.UUID
import java.util.Collections

/** Owns one analyzer and serializes camera input, analysis, and user transitions. */
class PlankHoldRuntime(private val clock: SessionClock, private val analyzer: PlankAnalyzer,
    private val config: PlankSessionConfig? = null, preparationDelayMs: Long? = null,
    recoveryDelayMs: Long? = preparationDelayMs, cameraViewQuality: PoseQualityThresholds? = null) {
    private val preparation = preparationDelayMs?.let { com.scare.app.session.PreparationWindow(it, recoveryDelayMs ?: it) }
    private val cameraView = cameraViewQuality?.let { CameraViewMonitor(it, ExerciseType.PLANK) }
    private val diagnostics = WorkoutDiagnostics(ExerciseType.PLANK, cameraViewQuality)
    private val phaseTimer = WorkoutPhaseTimer()
    private var state = PlankSessionState(config = config)
        set(value) {
            if (value.progress != field.progress) phaseTimer.transition(elapsed(), value.progress)
            field = value
        }
    private val ownerId = UUID.randomUUID().toString()
    private var sequence = 0L
    private var segment = 0L
    private var lastInputTimestamp = -1L
    private var lastProcessedSequence = -1L
    private var lastProcessedTimestamp = -1L
    private var holdAnchor: Long? = null
    private var interruptedAt: Long? = null
    private var awaitingCameraView = false
    private var startedMonotonic: Long? = null
    private var lastMonotonic: Long? = null
    private var pausedPreparationReason: WorkoutPreparationReason? = null
    private var returnProgress: WorkoutSessionProgress? = null
    private var returnPreparation: WorkoutPreparationReason? = null
    private val pending = linkedMapOf<Long, PoseInputToken>()
    private var isClosed = false
    private val measuredSets = mutableListOf<HoldSetPoseMeasurement>()
    private val angleRanges = mutableMapOf<PoseAngle, PoseAngleRange>()
    private var measuredFrames = 0L
    private var holdView: CameraView? = null

    @Synchronized
    fun snapshot(): PlankSessionState {
        if (!isClosed && isAnalyzing() && preparation?.isStale(clock.monotonicNowMs()) == true) {
            if (state.progress == WorkoutSessionProgress.MEASURING) {
                diagnostics.recovery(clock.monotonicNowMs(), RecoveryTrigger.CAMERA_TIMEOUT)
                prepare(WorkoutPreparationReason.ANALYSIS_RECOVERY)
            }
            preparation.reset(); holdAnchor = null; pending.clear()
        }
        return state.copy(durationMs = elapsed(), readiness = preparation?.view?.copy(
            recovering = state.preparationReason.usesRecoveryCountdown(), cameraView = cameraView?.view,
            awaitingCameraView = awaitingCameraView))
    }

    @Synchronized
    internal fun diagnosticSnapshot(): WorkoutDiagnosticSnapshot =
        diagnostics.snapshot(state.progress, cameraView?.view, holdMs = state.acceptedHoldDurationMs)

    /** Capture before inference; never attach current ownership to a result on arrival. */
    @Synchronized
    fun captureInput(timestampMs: Long): PoseInputToken? {
        if (preparation != null) snapshot()
        if (isClosed || timestampMs < 0 || timestampMs <= lastInputTimestamp) return null
        val activeSegment = state.measurementSegmentId ?: return null
        lastInputTimestamp = timestampMs
        sequence = Math.addExact(sequence, 1)
        val token = PoseInputToken(ownerId, activeSegment, sequence, timestampMs)
        diagnostics.capture(token, clock.monotonicNowMs())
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
        val now = clock.monotonicNowMs()
        diagnostics.received(token, now)
        pending.entries.removeAll { it.key <= token.sequenceNumber }
        val angle = cameraView?.observe(frame)
        if (angle?.settling == true || angle?.conflictingDirection == true) {
            holdAnchor = null
            val tracking = if (frame.points.isEmpty()) PoseTrackingStatus.NO_POSE else PoseTrackingStatus.LOW_CONFIDENCE
            awaitingCameraView = tracking != PoseTrackingStatus.NO_POSE
            if (tracking == PoseTrackingStatus.NO_POSE)
                diagnostics.observe(frame, angle.view, tracking, preparing = true, ready = false)
            else diagnostics.directionSettling(angle.conflictingDirection)
            if (state.progress == WorkoutSessionProgress.MEASURING) {
                interruptedAt = now
                diagnostics.recovery(now, if (tracking == PoseTrackingStatus.NO_POSE) RecoveryTrigger.TRACKING_LOST
                    else RecoveryTrigger.DIRECTION_CHANGED, angle.observedView?.let { angle.view to it })
                prepare(WorkoutPreparationReason.ANALYSIS_RECOVERY)
            }
            preparation?.observe(tracking, eligible = false, preparing = true, nowMs = now)
            return FrameAnalysisResult(ExerciseType.PLANK, frame.timestampMs, tracking, null, null,
                state.acceptedHoldDurationMs, emptyList())
        }
        awaitingCameraView = false
        var sample: PoseAngleSample? = null
        val result = analyzer.analyze(frame) { sample = it }
        val valid = result.trackingStatus == PoseTrackingStatus.TRACKING &&
            result.phase == PlankPhase.HOLDING && result.feedback.none { it.severity == FeedbackSeverity.ERROR }
        val preparing = state.progress == WorkoutSessionProgress.PREPARING
        diagnostics.observe(frame, angle?.view, result.trackingStatus, preparing, valid)
        val allowed = preparation?.observe(result.trackingStatus, valid,
            preparing, now,
            state.preparationReason.usesRecoveryCountdown(),
            state.preparationReason == WorkoutPreparationReason.AUTOMATIC_NEXT_SET ||
                interruptedAt?.let { now - it <= PlankSessionConfig.CAMERA_MAX_OBSERVATION_GAP_MS } == true) ?: true
        if (valid && allowed) {
            if (preparing) {
                interruptedAt = null
                diagnostics.startedMeasuring(now)
            }
            // The first valid frame of every segment/recovery is baseline only.
            val gap = if (preparing) 0L else holdAnchor?.let { frame.timestampMs - it } ?: 0L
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
            if (acceptedDelta > 0 && angle != null) {
                holdView = if (holdView == null || holdView == angle.assessmentView)
                    angle.assessmentView else CameraView.MIXED
            }
            if (config != null && (angle == null || angle.assessmentView == CameraView.SIDE)) sample?.let { angles ->
                measuredFrames++
                angles.angles.forEach { (angle, value) ->
                    val previous = angleRanges[angle]
                    angleRanges[angle] = if (previous == null) PoseAngleRange(value, value)
                        else PoseAngleRange(minOf(previous.minDegrees, value), maxOf(previous.maxDegrees, value))
                }
            }
            val queuedDuringPreparation = preparing && preparation != null && sequence > token.sequenceNumber
            holdAnchor = frame.timestampMs.takeUnless { queuedDuringPreparation }
            if (queuedDuringPreparation) pending.clear()
            if (config != null && state.currentSetHoldDurationMs == config.goal.holdDurationMsPerSet) completeSet()
        } else {
            // Keep analysis active to show current feedback, but never bridge an invalid interval.
            holdAnchor = null
            if (!valid && state.progress == WorkoutSessionProgress.MEASURING && preparation?.needsRecovery(now) == true) {
                diagnostics.recovery(now, if (result.trackingStatus == PoseTrackingStatus.TRACKING)
                    RecoveryTrigger.HOLD_LOST else RecoveryTrigger.TRACKING_LOST)
                prepare(WorkoutPreparationReason.ANALYSIS_RECOVERY)
            }
        }
        return if (preparation == null) result else result.copy(
            phase = if (!allowed && preparing && result.phase == PlankPhase.HOLDING) PlankPhase.READY else result.phase,
            holdDurationMs = state.acceptedHoldDurationMs
        )
    }

    @Synchronized
    fun onUserEvent(event: WorkoutUserEvent): WorkoutEventDisposition {
        if (isClosed || state.progress == WorkoutSessionProgress.FINISHED) return WorkoutEventDisposition.IGNORED
        if (event == WorkoutUserEvent.CAMERA_CHANGED || event == WorkoutUserEvent.PAUSE) {
            interruptedAt = null
            awaitingCameraView = false
        }
        when (event) {
            WorkoutUserEvent.CAMERA_CHANGED -> {
                if (!isAnalyzing()) return WorkoutEventDisposition.IGNORED
                cameraView?.reset()
                prepare(state.preparationReason ?: WorkoutPreparationReason.ANALYSIS_RECOVERY)
            }
            WorkoutUserEvent.START -> {
                if (state.progress != WorkoutSessionProgress.READY) return WorkoutEventDisposition.REJECTED
                startedMonotonic = readMonotonic()
                state = state.copy(sessionStatus = ExerciseSessionStatus.ACTIVE, startedAt = clock.utcNow())
                prepare(WorkoutPreparationReason.INITIAL)
            }
            WorkoutUserEvent.PAUSE -> {
                if (!isAnalyzing()) return WorkoutEventDisposition.REJECTED
                pausedPreparationReason = state.preparationReason
                stopSegment()
                state = state.copy(progress = WorkoutSessionProgress.PAUSED, preparationReason = null)
            }
            WorkoutUserEvent.RESUME -> {
                if (state.progress != WorkoutSessionProgress.PAUSED) return WorkoutEventDisposition.REJECTED
                prepare(pausedPreparationReason ?: WorkoutPreparationReason.RESUME)
                pausedPreparationReason = null
            }
            WorkoutUserEvent.REQUEST_EXIT -> {
                if (!isAnalyzing() && state.progress != WorkoutSessionProgress.PAUSED &&
                    state.progress != WorkoutSessionProgress.RESTING) return WorkoutEventDisposition.REJECTED
                returnProgress = state.progress
                returnPreparation = state.preparationReason
                stopSegment()
                state = state.copy(progress = WorkoutSessionProgress.EXIT_CONFIRMING, preparationReason = null,
                    canSaveCompletedSetsOnExit = returnProgress == WorkoutSessionProgress.RESTING)
            }
            WorkoutUserEvent.CONTINUE_WORKOUT -> {
                if (state.progress != WorkoutSessionProgress.EXIT_CONFIRMING) return WorkoutEventDisposition.REJECTED
                if (returnProgress == WorkoutSessionProgress.PAUSED || returnProgress == WorkoutSessionProgress.RESTING) {
                    state = state.copy(progress = checkNotNull(returnProgress), canSaveCompletedSetsOnExit = false)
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
            WorkoutUserEvent.CONFIRM_REST_EXIT -> {
                if (state.progress != WorkoutSessionProgress.EXIT_CONFIRMING || returnProgress != WorkoutSessionProgress.RESTING)
                    return WorkoutEventDisposition.REJECTED
                finishCompletedSets()
            }
            WorkoutUserEvent.START_NEXT_SET, WorkoutUserEvent.START_NEXT_SET_AUTOMATICALLY -> {
                if (config == null || state.progress != WorkoutSessionProgress.RESTING) return WorkoutEventDisposition.REJECTED
                state = state.copy(currentSetNumber = state.currentSetNumber + 1, currentSetHoldDurationMs = 0)
                prepare(if (event == WorkoutUserEvent.START_NEXT_SET_AUTOMATICALLY)
                    WorkoutPreparationReason.AUTOMATIC_NEXT_SET else WorkoutPreparationReason.NEXT_SET)
            }
            else -> return WorkoutEventDisposition.REJECTED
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
            state.currentSetNumber, state.currentSetHoldDurationMs, measuredFrames, angleRanges,
            holdView ?: cameraView?.view
        )
        holdView = null
        angleRanges.clear()
        measuredFrames = 0
        val completed = Collections.unmodifiableList(state.completedSetHoldDurations + state.currentSetHoldDurationMs)
        stopSegment()
        state = state.copy(completedSetHoldDurations = completed, currentSetHoldDurationMs = 0)
        if (completed.size == sessionConfig.goal.setCount) finishCompletedSets()
        else state = state.copy(progress = WorkoutSessionProgress.RESTING, preparationReason = null)
    }

    private fun finishCompletedSets() {
        val duration = elapsed()
        val end = clock.utcNow()
        val timing = phaseTimer.snapshot(duration)
        val outcome = PlankSessionOutcome(checkNotNull(config), state.completedSetHoldDurations,
            checkNotNull(state.startedAt), end, duration, measuredSets,
            if (cameraView == null) timing else timing.withObservedActivity(state.completedSetHoldDurations.sum()))
        state = state.copy(progress = WorkoutSessionProgress.FINISHED,
            sessionStatus = if (outcome.goalCompleted) ExerciseSessionStatus.COMPLETED else ExerciseSessionStatus.CANCELLED,
            preparationReason = null, endedAt = end, durationMs = duration, outcome = outcome,
            canSaveCompletedSetsOnExit = false)
    }
    private fun isAnalyzing() = state.progress == WorkoutSessionProgress.PREPARING ||
        state.progress == WorkoutSessionProgress.MEASURING

    private fun prepare(reason: WorkoutPreparationReason) {
        preparation?.reset()
        stopSegment()
        if (config?.thresholds?.maxInclinationFromHorizontalDeg != null) analyzer.resetTracking()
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
