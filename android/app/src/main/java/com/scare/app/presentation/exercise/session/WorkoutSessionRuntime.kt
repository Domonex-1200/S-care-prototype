package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.FrameAnalysisResult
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
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.session.WorkoutSessionState
import com.scare.app.session.WorkoutTopEvidence
import com.scare.app.session.WorkoutTransition
import java.util.UUID

data class WorkoutProcessedFrame(val analysis: FrameAnalysisResult, val transition: WorkoutTransition)

/** Serializes analyzer + controller; capture may run on the camera input thread. */
class WorkoutSessionRuntime(
    goal: RepetitionWorkoutGoal,
    private val clock: SessionClock,
    private val binding: RepetitionAnalyzerBinding,
    preparationDelayMs: Long? = null
) {
    init {
        require(goal.exerciseType == binding.analyzer.exerciseType)
    }

    private val controller = WorkoutSessionController(goal, clock)
    private val preparation = preparationDelayMs?.let { com.scare.app.session.PreparationWindow(it) }
    private val ownerId = UUID.randomUUID().toString()
    private var sequence = 0L
    private var lastInputTimestamp = -1L
    private var lastProcessedSequence = -1L
    private var lastProcessedTimestamp = -1L
    private val pending = linkedMapOf<Long, PoseInputToken>()
    private var isClosed = false
    private val poseCollector = RepetitionPoseCollector()
    private var measuredOutcome: WorkoutSessionOutcome? = null
    private var measuredCandidate: WorkoutSaveCandidate? = null

    @Synchronized
    fun snapshot(): WorkoutSessionState {
        val before = controller.state
        if (!isClosed && preparation?.isStale(clock.monotonicNowMs()) == true && before.progress in setOf(WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.MEASURING)) {
            if (before.progress == WorkoutSessionProgress.MEASURING) controller.recoverTracking()
            preparation.reset(); pending.clear(); poseCollector.resetSegment()
        }
        val state = controller.state
        return state.copy(outcome = measuredOutcome, saveCandidate = measuredCandidate,
            readiness = preparation?.view?.copy(recovering = state.preparationReason == com.scare.app.session.WorkoutPreparationReason.ANALYSIS_RECOVERY))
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
        val before = controller.state
        var sample: PoseAngleSample? = null
        val result = binding.analyze(frame) { sample = it }
        val actualTop = binding.confirmsTop(frame, result)
        val allowed = preparation?.observe(result.trackingStatus,
            before.progress != WorkoutSessionProgress.PREPARING || actualTop,
            before.progress == WorkoutSessionProgress.PREPARING, clock.monotonicNowMs()) ?: true
        if (preparation != null && before.progress == WorkoutSessionProgress.MEASURING &&
            result.trackingStatus != com.scare.app.analysis.common.PoseTrackingStatus.TRACKING) {
            val transition = controller.recoverTracking()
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
        poseCollector.observe(before, after, evidence != null, result.repetitionCount, sample)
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
            WorkoutUserEvent.REQUEST_DISCARD -> controller.requestDiscard()
            WorkoutUserEvent.CANCEL_DISCARD -> controller.cancelDiscard()
            WorkoutUserEvent.CONFIRM_DISCARD -> controller.confirmDiscard()
            WorkoutUserEvent.START_NEXT_SET -> controller.startNextSet()
            WorkoutUserEvent.RETRY_SAVE -> controller.retrySave()
            WorkoutUserEvent.RETURN_TO_WORKOUT -> controller.returnToWorkout()
            WorkoutUserEvent.CAMERA_CHANGED -> controller.recoverTracking()
        }
        pruneInputs()
        if (previousSegment != controller.state.measurementSegmentId) { poseCollector.resetSegment(); preparation?.reset() }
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
            else -> candidate.copy(poseMeasurements = poseCollector.snapshot())
        }
        val outcome = transition.outcome ?: return transition
        val measurements = if (outcome.reason == WorkoutEndReason.RECORD_DISCARDED) {
            poseCollector.clear()
            emptyList()
        }
            else poseCollector.snapshot()
        val measured = outcome.copy(poseMeasurements = measurements)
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

    private companion object {
        const val MAX_PENDING_INPUTS = 64
    }
}
