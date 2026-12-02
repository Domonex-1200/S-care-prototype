package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.squat.SquatFeedbackCode
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.CameraViewMonitor
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.session.RepetitionPoseCollector
import com.scare.app.session.WorkoutEndReason
import com.scare.app.session.WorkoutSaveCandidate
import com.scare.app.session.WorkoutSessionOutcome
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutAnalysisResult
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutSessionController
import com.scare.app.session.usesRecoveryCountdown
import com.scare.app.session.withObservedActivity
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.session.WorkoutPreparationReason
import com.scare.app.session.WorkoutSessionState
import com.scare.app.session.WorkoutTopEvidence
import com.scare.app.session.WorkoutTransition
import com.scare.app.session.WorkoutEventDisposition
import java.util.UUID

data class WorkoutProcessedFrame(val analysis: FrameAnalysisResult, val transition: WorkoutTransition)

/** Serializes analyzer + controller; capture may run on the camera input thread. */
class WorkoutSessionRuntime(
    goal: RepetitionWorkoutGoal,
    private val clock: SessionClock,
    private val binding: RepetitionAnalyzerBinding,
    preparationDelayMs: Long? = null, recoveryDelayMs: Long? = preparationDelayMs,
    cameraViewQuality: PoseQualityThresholds? = null, private val selectedView: CameraView? = null
) {
    init {
        require(goal.exerciseType == binding.analyzer.exerciseType)
        require(selectedView == null || goal.exerciseType == ExerciseType.SQUAT && cameraViewQuality != null &&
            (selectedView == CameraView.FRONT || selectedView == CameraView.SIDE))
    }

    private val controller = WorkoutSessionController(goal, clock)
    private val preparation = preparationDelayMs?.let { com.scare.app.session.PreparationWindow(it, recoveryDelayMs ?: it) }
    private val cameraView = cameraViewQuality?.let { CameraViewMonitor(it, goal.exerciseType, selectedView) }
    private val diagnostics = WorkoutDiagnostics(goal.exerciseType, cameraViewQuality)
    private val unclassifiedMovement = cameraViewQuality?.let { UnclassifiedMovementMonitor(goal.exerciseType, it) }
    private val ownerId = UUID.randomUUID().toString()
    private var sequence = 0L
    private var lastInputTimestamp = -1L
    private var lastProcessedSequence = -1L
    private var lastProcessedTimestamp = -1L
    private var analyzedSegment: Long? = null
    private var lastReliableFrame: Long? = null
    private var awaitingCameraView = false
    private var interruptedAt: Long? = null
    private var previousMotionFrame: Long? = null
    private var observedExerciseMs = 0L
    private val pending = linkedMapOf<Long, PoseInputToken>()
    private var isClosed = false
    private val poseCollector = RepetitionPoseCollector()
    private var measuredOutcome: WorkoutSessionOutcome? = null
    private var measuredCandidate: WorkoutSaveCandidate? = null

    @Synchronized
    fun snapshot(): WorkoutSessionState {
        val before = controller.state
        if (!isClosed && preparation?.isStale(clock.monotonicNowMs()) == true && before.progress in setOf(WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.MEASURING)) {
            if (before.progress == WorkoutSessionProgress.MEASURING) {
                diagnostics.recovery(clock.monotonicNowMs(), RecoveryTrigger.CAMERA_TIMEOUT)
                controller.recoverTracking()
            }
            preparation.reset(); pending.clear(); poseCollector.resetSegment()
            unclassifiedMovement?.reset()
            previousMotionFrame = null
        }
        val state = controller.state
        return state.copy(outcome = measuredOutcome, saveCandidate = measuredCandidate,
            activeExerciseMs = observedExerciseMs.takeIf { cameraView != null },
            readiness = preparation?.view?.copy(recovering = state.preparationReason.usesRecoveryCountdown(),
                cameraView = cameraView?.view, awaitingCameraView = awaitingCameraView))
    }

    @Synchronized
    internal fun diagnosticSnapshot(): WorkoutDiagnosticSnapshot = controller.state.let {
        diagnostics.snapshot(it.progress, cameraView?.view, repetitions = it.totalRepetitions).copy(selectedView = selectedView)
    }

    /** Call before asynchronous inference, never from the result callback. */
    @Synchronized
    fun captureInput(timestampMs: Long): PoseInputToken? {
        if (preparation != null) snapshot()
        if (isClosed || timestampMs < 0 || timestampMs <= lastInputTimestamp) return null
        val segment = controller.state.measurementSegmentId ?: return null
        lastInputTimestamp = timestampMs
        sequence = Math.addExact(sequence, 1)
        val token = PoseInputToken(ownerId, segment, sequence, timestampMs)
        diagnostics.capture(token, clock.monotonicNowMs())
        pending[sequence] = token
        while (pending.size > MAX_PENDING_INPUTS) pending.remove(pending.keys.first())
        return token
    }

    @Synchronized
    fun onFrame(frame: PoseFrame, token: PoseInputToken?): WorkoutProcessedFrame? {
        if (preparation != null) snapshot()
        if (isClosed || token == null || token.ownerId != ownerId ||
            token.timestampMs != frame.timestampMs || pending[token.sequenceNumber] != token ||
            token.measurementSegmentId != controller.state.measurementSegmentId
        ) return null
        pending.remove(token.sequenceNumber)
        if (token.sequenceNumber <= lastProcessedSequence || frame.timestampMs <= lastProcessedTimestamp) {
            return null
        }
        lastProcessedSequence = token.sequenceNumber
        lastProcessedTimestamp = frame.timestampMs
        val now = clock.monotonicNowMs()
        diagnostics.received(token, now)
        val before = controller.state
        if (analyzedSegment != before.measurementSegmentId) {
            if (preparation != null || cameraView != null) binding.resetSegment()
            lastReliableFrame = null
            previousMotionFrame = null
            unclassifiedMovement?.reset()
            analyzedSegment = before.measurementSegmentId
        }
        val angle = cameraView?.observe(frame) { observed ->
            before.progress == WorkoutSessionProgress.MEASURING &&
                binding.continuesFrontalMotion(frame, requireStableSupport = observed == CameraView.SIDE)
        }
        if (angle?.settling == true || angle?.conflictingDirection == true) {
            val status = if (frame.points.isEmpty()) PoseTrackingStatus.NO_POSE else PoseTrackingStatus.LOW_CONFIDENCE
            awaitingCameraView = angle.conflictingDirection && status != PoseTrackingStatus.NO_POSE
            if (status == PoseTrackingStatus.NO_POSE)
                diagnostics.observe(frame, angle.view, status, preparing = true, ready = false)
            else diagnostics.directionSettling(angle.conflictingDirection)
            previousMotionFrame = null
            val transition = if (before.progress == WorkoutSessionProgress.MEASURING) {
                interruptedAt = now
                diagnostics.recovery(now, if (status == PoseTrackingStatus.NO_POSE) RecoveryTrigger.TRACKING_LOST
                    else RecoveryTrigger.DIRECTION_CHANGED, angle.observedView?.let { angle.view to it })
                poseCollector.resetSegment()
                unclassifiedMovement?.reset()
                controller.recoverTracking().also { preparation?.reset(); pruneInputs() }
            } else WorkoutTransition(WorkoutEventDisposition.IGNORED)
            preparation?.observe(status, eligible = false, preparing = true, nowMs = now)
            return WorkoutProcessedFrame(FrameAnalysisResult(binding.analyzer.exerciseType, frame.timestampMs,
                status, null, 0, null, emptyList()), transition)
        }
        awaitingCameraView = false
        var sample: PoseAngleSample? = null
        val result = binding.analyzeAt(frame, angle?.view, angle?.assessmentView,
            requireStandingReturn = interruptedAt != null) { sample = it }
        val actualTop = binding.confirmsTop(frame, result, angle?.view)
        val tracking = result.trackingStatus == PoseTrackingStatus.TRACKING
        val waitingForFootSupport = !tracking && angle?.view == CameraView.FRONT &&
            before.progress == WorkoutSessionProgress.MEASURING && binding.waitsForFrontalSupport(frame)
        diagnostics.observe(frame, angle?.view, result.trackingStatus,
            before.progress == WorkoutSessionProgress.PREPARING, actualTop, waitingForFootSupport)
        val allowed = preparation?.observe(result.trackingStatus,
            before.progress != WorkoutSessionProgress.PREPARING || actualTop,
            before.progress == WorkoutSessionProgress.PREPARING, now,
            before.preparationReason.usesRecoveryCountdown(),
            before.preparationReason == WorkoutPreparationReason.AUTOMATIC_NEXT_SET ||
                interruptedAt?.let { now - it <= MEASUREMENT_JITTER_MS } == true) ?: true
        val briefDrop = !tracking && lastReliableFrame?.let { frame.timestampMs - it <= MEASUREMENT_JITTER_MS } == true
        if (tracking) lastReliableFrame = frame.timestampMs
        if (before.progress == WorkoutSessionProgress.MEASURING && !tracking && !waitingForFootSupport &&
            preparation?.needsRecovery(now) == true) {
            previousMotionFrame = null
            diagnostics.recovery(now, RecoveryTrigger.TRACKING_LOST)
            val transition = controller.recoverTracking()
            preparation.reset()
            pruneInputs(); poseCollector.resetSegment()
            return WorkoutProcessedFrame(result, transition)
        }
        val evidence = if (actualTop && allowed) {
            WorkoutTopEvidence(token.measurementSegmentId, token.sequenceNumber, frame.timestampMs, result.exerciseType)
        } else null
        val transition = controller.onAnalysis(
            WorkoutAnalysisResult(token.measurementSegmentId, token.sequenceNumber, result, evidence)
        )
        pruneInputs()
        val after = controller.state
        if (angle != null) observeExerciseTime(frame.timestampMs, before, after, result)
        if (before.progress == WorkoutSessionProgress.MEASURING && after.progress == WorkoutSessionProgress.PREPARING) {
            diagnostics.recovery(now, RecoveryTrigger.ANALYSIS_SEQUENCE)
        }
        if (before.progress == WorkoutSessionProgress.PREPARING && after.progress == WorkoutSessionProgress.MEASURING) {
            interruptedAt = null
            diagnostics.startedMeasuring(now)
            unclassifiedMovement?.observe(frame, result.trackingStatus, analyzerInMotion = false, repetitionResolved = false)
        }
        if (before.progress == WorkoutSessionProgress.MEASURING) {
            val accepted = after.totalRepetitions - before.totalRepetitions
            val rejected = binding.rejection(angle?.view)
            diagnostics.repetition(now, accepted, rejected, result.feedback.any { it.code == SquatFeedbackCode.HEEL_LIFT })
            unclassifiedMovement?.observe(frame, result.trackingStatus, binding.inMotion(result),
                accepted > 0 || rejected != null)?.let { diagnostics.unclassifiedMovement(now, it) }
        }
        // An isolated uncertain frame contributes no measurement. Keep the observed endpoints.
        if (preparation == null || !briefDrop) {
            poseCollector.observe(before, after, evidence != null, result.repetitionCount, sample)
        }
        if (before.measurementSegmentId != after.measurementSegmentId) poseCollector.resetSegment()
        return WorkoutProcessedFrame(result, withMeasurements(transition))
    }

    @Synchronized
    fun onUserEvent(event: WorkoutUserEvent): WorkoutTransition? {
        if (isClosed) return null
        val previousSegment = controller.state.measurementSegmentId
        val transition = when (event) {
            WorkoutUserEvent.START -> controller.start()
            WorkoutUserEvent.PAUSE -> controller.pause()
            WorkoutUserEvent.RESUME -> controller.resume()
            WorkoutUserEvent.REQUEST_EXIT -> controller.requestExit()
            WorkoutUserEvent.CONTINUE_WORKOUT -> controller.continueWorkout()
            WorkoutUserEvent.SAVE_AND_EXIT -> controller.saveAndExit()
            WorkoutUserEvent.CONFIRM_REST_EXIT -> controller.confirmRestExit()
            WorkoutUserEvent.REQUEST_DISCARD -> controller.requestDiscard()
            WorkoutUserEvent.CANCEL_DISCARD -> controller.cancelDiscard()
            WorkoutUserEvent.CONFIRM_DISCARD -> controller.confirmDiscard()
            WorkoutUserEvent.START_NEXT_SET -> controller.startNextSet()
            WorkoutUserEvent.START_NEXT_SET_AUTOMATICALLY -> controller.startNextSet(automatic = true)
            WorkoutUserEvent.RETRY_SAVE -> controller.retrySave()
            WorkoutUserEvent.RETURN_TO_WORKOUT -> controller.returnToWorkout()
            WorkoutUserEvent.CAMERA_CHANGED -> controller.recoverTracking().also { cameraView?.reset() }
        }
        pruneInputs()
        if (previousSegment != controller.state.measurementSegmentId) {
            poseCollector.resetSegment(); preparation?.reset()
            previousMotionFrame = null
            interruptedAt = null
            awaitingCameraView = false
        }
        return withMeasurements(transition)
    }

    /** Trusted save adapter input, deliberately absent from WorkoutUserEvent. */
    @Synchronized
    fun acceptSaveResult(candidateId: String, requestId: String, status: WorkoutSaveStatus): WorkoutTransition? {
        if (isClosed) return null
        val transition = controller.onSaveResult(candidateId, requestId, status)
        pruneInputs()
        return withMeasurements(transition)
    }

    private fun withMeasurements(transition: WorkoutTransition): WorkoutTransition {
        val candidate = controller.state.saveCandidate
        measuredCandidate = when {
            candidate == null -> null
            candidate.candidateId == measuredCandidate?.candidateId -> measuredCandidate
            else -> candidate.copy(poseMeasurements = poseCollector.snapshot(),
                timing = if (cameraView == null) candidate.timing else candidate.timing?.withObservedActivity(observedExerciseMs))
        }
        val outcome = transition.outcome ?: return transition
        val measurements = if (outcome.reason == WorkoutEndReason.RECORD_DISCARDED) {
            poseCollector.clear()
            emptyList()
        }
            else poseCollector.snapshot()
        val measured = outcome.copy(poseMeasurements = measurements,
            timing = if (cameraView == null) outcome.timing else outcome.timing?.withObservedActivity(observedExerciseMs))
        measuredOutcome = measured
        return transition.copy(outcome = measured)
    }

    @Synchronized
    fun close() {
        if (isClosed) return
        isClosed = true
        pending.clear()
        poseCollector.clear()
        binding.analyzer.reset()
    }

    private fun pruneInputs() {
        val state = controller.state
        val currentSegment = state.measurementSegmentId
        pending.entries.removeAll { it.value.measurementSegmentId != currentSegment }
        if (state.progress != WorkoutSessionProgress.PREPARING && state.progress != WorkoutSessionProgress.MEASURING) {
            pending.clear()
        }
    }

    private fun observeExerciseTime(timestamp: Long, before: WorkoutSessionState, after: WorkoutSessionState,
        result: FrameAnalysisResult) {
        if (before.progress != WorkoutSessionProgress.MEASURING || result.trackingStatus != PoseTrackingStatus.TRACKING) {
            previousMotionFrame = null
            return
        }
        val previous = previousMotionFrame
        if (previous != null && timestamp - previous in 1..MEASUREMENT_JITTER_MS) observedExerciseMs += timestamp - previous
        previousMotionFrame = timestamp.takeIf {
            after.progress == WorkoutSessionProgress.MEASURING && binding.inMotion(result)
        }
    }

    private companion object {
        const val MAX_PENDING_INPUTS = 64
        const val MEASUREMENT_JITTER_MS = 450L
    }
}
