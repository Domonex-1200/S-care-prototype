package com.scare.app.presentation.exercise.pushup

import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.pushup.PushUpAnalyzer
import com.scare.app.analysis.pushup.PushUpFeedbackCode
import com.scare.app.analysis.pushup.PushUpPhase
import com.scare.app.analysis.pushup.PushUpPoseRequirements
import com.scare.app.pose.PoseFrame
import com.scare.app.presentation.exercise.session.RepetitionPoseFixture
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.testQuality
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.WorkoutEndReason
import com.scare.app.session.WorkoutEventDisposition
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PushUpExerciseViewModelTest {
    private val clock = FakeSessionClock()
    private var timestamp = 0L

    private fun viewModel(queue: MutableList<() -> Unit>? = null) =
        PushUpExerciseViewModel(PushUpAnalyzer(testQuality), dispatchResult = { action ->
            if (queue == null) action() else { queue.add(action); Unit }
        }).also { it.configureSession(RepetitionWorkoutGoal(ExerciseType.PUSH_UP, 3, 2), clock, testQuality) }

    private fun frame(elbow: Double = 170.0, body: Double = 175.0,
                      leftConfidence: Float = 0.9f, rightConfidence: Float = 0.9f): PoseFrame {
        timestamp += 10
        val frame = RepetitionPoseFixture.pushUp(timestamp, elbow, body)
        return frame.copy(points = frame.points.mapValues { (landmark, point) ->
            val confidence = if (landmark in PushUpPoseRequirements.leftSide) leftConfidence else rightConfidence
            point.copy(visibility = confidence, presence = confidence)
        })
    }

    private fun deliver(vm: PushUpExerciseViewModel, frame: PoseFrame) =
        vm.onSourcedPoseFrame(frame, vm.capturePoseInput(frame.timestampMs))

    private fun feed(vm: PushUpExerciseViewModel, elbow: Double = 170.0) = deliver(vm, frame(elbow))

    private fun start(vm: PushUpExerciseViewModel) {
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
    }

    private fun repetition(vm: PushUpExerciseViewModel) {
        listOf(130.0, 100.0, 130.0, 170.0).forEach { feed(vm, it) }
    }

    @Test
    fun `READY requires explicit START and initial bottom or descending cannot create a repetition`() {
        val vm = viewModel()
        assertEquals(WorkoutSessionProgress.READY, vm.uiState.session?.progress)
        assertNull(vm.uiState.session?.startedAt)
        assertNull(vm.capturePoseInput(1))
        vm.onUserEvent(WorkoutUserEvent.START)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, 100.0)
        feed(vm, 130.0)
        assertEquals(PoseTrackingStatus.TRACKING, vm.uiState.trackingStatus)
        assertNull(vm.uiState.phase)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(0, vm.uiState.repetitionCount)
        feed(vm, 160.0)
        assertEquals(PushUpPhase.TOP, vm.uiState.phase)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        assertEquals(0, vm.uiState.repetitionCount)
        repetition(vm)
        assertEquals(1, vm.uiState.repetitionCount)
        assertEquals(1, vm.uiState.session?.currentSetRepetitions)
    }

    @Test
    fun `pause resume absorbs old partial movement and rejects the previous segment token`() {
        val vm = viewModel()
        start(vm)
        repetition(vm)
        feed(vm, 130.0)
        feed(vm, 100.0)
        val oldFrame = frame(130.0)
        val oldToken = vm.capturePoseInput(oldFrame.timestampMs)
        val oldSegment = vm.uiState.session?.measurementSegmentId
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        feed(vm)
        clock.advance(2_000)
        vm.refreshSessionState()
        assertEquals(WorkoutSessionProgress.PAUSED, vm.uiState.session?.progress)
        assertEquals(1, vm.uiState.repetitionCount)
        assertEquals(2_000L, vm.uiState.session?.durationMs)
        vm.onUserEvent(WorkoutUserEvent.RESUME)
        assertNotEquals(oldSegment, vm.uiState.session?.measurementSegmentId)
        val before = vm.uiState
        vm.onSourcedPoseFrame(oldFrame, oldToken)
        assertEquals(before, vm.uiState)
        feed(vm, 130.0)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        assertEquals(1, vm.uiState.repetitionCount)
        repetition(vm)
        assertEquals(2, vm.uiState.repetitionCount)
    }

    @Test
    fun `rest has no automatic analysis and manual next set requires new TOP before counting`() {
        val vm = viewModel()
        start(vm)
        repeat(3) { repetition(vm) }
        assertEquals(WorkoutSessionProgress.RESTING, vm.uiState.session?.progress)
        assertEquals(listOf(3), vm.uiState.session?.completedSetRepetitions)
        repetition(vm)
        assertEquals(3, vm.uiState.repetitionCount)
        assertEquals(WorkoutEventDisposition.APPLIED, vm.onUserEvent(WorkoutUserEvent.START_NEXT_SET)?.disposition)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(2, vm.uiState.session?.currentSetNumber)
        assertEquals(0, vm.uiState.session?.currentSetRepetitions)
        assertEquals(3, vm.uiState.session?.totalRepetitions)
        feed(vm, 100.0)
        feed(vm, 130.0)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        assertEquals(3, vm.uiState.repetitionCount)
        repeat(3) { repetition(vm) }
        assertEquals(WorkoutEndReason.GOAL_COMPLETED, vm.uiState.session?.outcome?.reason)
        assertEquals(6, vm.uiState.repetitionCount)
        val ended = vm.uiState.session
        clock.advance(5_000)
        vm.refreshSessionState()
        repetition(vm)
        assertEquals(ended, vm.uiState.session)
    }

    @Test
    fun `chosen left side remains sticky through tracking loss and pause resume without fallback`() {
        val vm = viewModel()
        vm.onUserEvent(WorkoutUserEvent.START)
        deliver(vm, frame(leftConfidence = 0.9f, rightConfidence = 0.7f))
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        deliver(vm, frame(leftConfidence = 0.1f, rightConfidence = 0.99f))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, vm.uiState.trackingStatus)
        assertEquals(0, vm.uiState.repetitionCount)
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        vm.onUserEvent(WorkoutUserEvent.RESUME)
        deliver(vm, frame(leftConfidence = 0.1f, rightConfidence = 0.99f))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, vm.uiState.trackingStatus)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, 130.0)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        repetition(vm)
        assertEquals(1, vm.uiState.repetitionCount)
    }

    @Test
    fun `raw and duplicate sourced callbacks do not double count or alter the configured session`() {
        val vm = viewModel()
        start(vm)
        listOf(130.0, 100.0, 130.0, 170.0).forEach { angle ->
            val frame = frame(angle)
            val token = vm.capturePoseInput(frame.timestampMs)
            val before = vm.uiState
            vm.onPoseFrame(frame)
            assertEquals(before, vm.uiState)
            vm.onSourcedPoseFrame(frame, token)
            val after = vm.uiState
            vm.onSourcedPoseFrame(frame, token)
            assertEquals(after, vm.uiState)
        }
        assertEquals(1, vm.uiState.repetitionCount)
    }

    @Test
    fun `shallow pushup forwards elbow warning without recognizing a repetition`() {
        val vm = viewModel()
        start(vm)
        feed(vm, 130.0)
        feed(vm)
        assertEquals(0, vm.uiState.repetitionCount)
        val feedback = vm.uiState.feedback.single()
        assertEquals(PushUpFeedbackCode.INSUFFICIENT_DEPTH, feedback.code)
        assertEquals(FeedbackSeverity.WARNING, feedback.severity)
        assertEquals(BodyPart.ELBOW, feedback.target)
    }

    @Test
    fun `bottom body alignment feedback is forwarded unchanged from the existing analyzer`() {
        listOf(175.0 to null, 166.0 to FeedbackSeverity.WARNING, 160.0 to FeedbackSeverity.ERROR)
            .forEach { (bodyAngle, severity) ->
                val vm = viewModel()
                val reference = PushUpAnalyzer(testQuality)
                vm.onUserEvent(WorkoutUserEvent.START)
                listOf(frame(), frame(130.0, bodyAngle), frame(100.0, bodyAngle)).forEach { frame ->
                    val expected = reference.analyze(frame)
                    deliver(vm, frame)
                    assertEquals(expected.feedback, vm.uiState.feedback)
                }
                assertEquals(PushUpPhase.BOTTOM, vm.uiState.phase)
                assertEquals(0, vm.uiState.repetitionCount)
                if (severity == null) {
                    assertTrue(vm.uiState.feedback.isEmpty())
                } else {
                    val feedback = vm.uiState.feedback.single()
                    assertEquals(PushUpFeedbackCode.BODY_MISALIGNMENT, feedback.code)
                    assertEquals(severity, feedback.severity)
                    assertEquals(BodyPart.HIP, feedback.target)
                }
            }
    }

    @Test
    fun `previous session queued callbacks and callbacks after clear cannot update the UI`() {
        val queue = mutableListOf<() -> Unit>()
        val vm = viewModel(queue)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
        vm.onUserEvent(WorkoutUserEvent.CONFIRM_DISCARD)
        vm.configureSession(RepetitionWorkoutGoal(ExerciseType.PUSH_UP, 3, 2), clock, testQuality)
        vm.onUserEvent(WorkoutUserEvent.START)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        val store = ViewModelStore()
        store.put("pushup", vm)
        feed(vm, 100.0)
        val before = vm.uiState
        store.clear()
        queue.removeAt(0)()
        assertEquals(before, vm.uiState)
        assertNull(vm.capturePoseInput(timestamp + 10))
        assertNull(vm.onUserEvent(WorkoutUserEvent.PAUSE))
    }

    @Test
    fun `active session cannot be reset or replaced and wrong exercise goals are rejected`() {
        val vm = viewModel()
        start(vm)
        assertThrows(IllegalStateException::class.java) { vm.reset() }
        assertThrows(IllegalStateException::class.java) {
            vm.configureSession(RepetitionWorkoutGoal(ExerciseType.PUSH_UP, 1, 1), clock, testQuality)
        }
        assertThrows(IllegalArgumentException::class.java) {
            vm.configureSession(RepetitionWorkoutGoal(ExerciseType.LUNGE, 1, 1), clock, testQuality)
        }
    }

    @Test
    fun `exit cancellation requires preparation and discard preserves the final count`() {
        val vm = viewModel()
        start(vm)
        repetition(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.CONTINUE_WORKOUT)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(1, vm.uiState.repetitionCount)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
        vm.onUserEvent(WorkoutUserEvent.CANCEL_DISCARD)
        assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, vm.uiState.session?.progress)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
        vm.onUserEvent(WorkoutUserEvent.CONFIRM_DISCARD)
        assertEquals(WorkoutEndReason.RECORD_DISCARDED, vm.uiState.session?.outcome?.reason)
        assertEquals(1, vm.uiState.repetitionCount)
        assertNull(vm.uiState.session?.saveAttempt)
        vm.reset()
        assertNull(vm.uiState.session)
    }

    @Test
    fun `unknown save results block return until a trusted confirmed failure arrives`() {
        val vm = viewModel()
        start(vm)
        repetition(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.SAVE_AND_EXIT)
        val attempt = checkNotNull(vm.uiState.session?.saveAttempt)
        vm.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.OUTCOME_UNKNOWN)
        vm.onUserEvent(WorkoutUserEvent.RETURN_TO_WORKOUT)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, vm.uiState.session?.progress)
        vm.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        vm.onUserEvent(WorkoutUserEvent.RETURN_TO_WORKOUT)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(1, vm.uiState.repetitionCount)
    }
    @Test fun `analysis timestamp advances only for accepted sourced results not clock refresh`() {
        val vm = viewModel()
        assertNull(vm.uiState.analysisTimestampMs)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        val first = timestamp
        assertEquals(first, vm.uiState.analysisTimestampMs)
        repeat(5) { vm.refreshSessionState() }
        assertEquals(first, vm.uiState.analysisTimestampMs)
        feed(vm)
        assertEquals(timestamp, vm.uiState.analysisTimestampMs)
        val accepted = vm.uiState.analysisTimestampMs
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        feed(vm)
        assertEquals(accepted, vm.uiState.analysisTimestampMs)
    }
}
