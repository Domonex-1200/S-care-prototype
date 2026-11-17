package com.scare.app.presentation.exercise.lunge

import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.analysis.lunge.LungePhase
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class LungeExerciseViewModelTest {
    private val clock = FakeSessionClock()
    private var timestamp = 0L

    private fun viewModel(queue: MutableList<() -> Unit>? = null, repetitions: Int = 3, sets: Int = 2) =
        LungeExerciseViewModel(LungeAnalyzer(testQuality), dispatchResult = { action ->
            if (queue == null) action() else { queue.add(action); Unit }
        }).also { it.configureSession(RepetitionWorkoutGoal(ExerciseType.LUNGE, repetitions, sets), clock, testQuality) }

    private fun frame(left: Double = 170.0, right: Double = 170.0,
                      leftX: Float = 0.75f, rightX: Float = 0.4f): PoseFrame {
        timestamp += 10
        return RepetitionPoseFixture.knees(timestamp, left, right, leftX, rightX)
    }

    private fun deliver(vm: LungeExerciseViewModel, frame: PoseFrame) =
        vm.onSourcedPoseFrame(frame, vm.capturePoseInput(frame.timestampMs))

    private fun feed(vm: LungeExerciseViewModel, left: Double = 170.0, right: Double = 170.0,
                     leftX: Float = 0.75f, rightX: Float = 0.4f) = deliver(vm, frame(left, right, leftX, rightX))

    private fun start(vm: LungeExerciseViewModel) {
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
    }

    private fun repetition(vm: LungeExerciseViewModel, leftFront: Boolean = true) {
        listOf(120.0, 90.0, 120.0, 170.0).forEach { angle ->
            if (leftFront) feed(vm, left = angle) else feed(vm, right = angle, leftX = 0.4f, rightX = 0.75f)
        }
    }

    @Test
    fun `configure stays READY and START requires both knees at TOP`() {
        val vm = viewModel()
        assertEquals(WorkoutSessionProgress.READY, vm.uiState.session?.progress)
        assertNull(vm.uiState.session?.startedAt)
        assertNull(vm.capturePoseInput(1))
        vm.onUserEvent(WorkoutUserEvent.START)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, left = 120.0)
        assertEquals(PoseTrackingStatus.TRACKING, vm.uiState.trackingStatus)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, right = 120.0)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(LungePhase.TOP, vm.uiState.phase)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        assertEquals(0, vm.uiState.repetitionCount)
    }

    @Test
    fun `a retained TOP phase does not replace actual bilateral TOP after resume`() {
        val vm = viewModel()
        start(vm)
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        vm.onUserEvent(WorkoutUserEvent.RESUME)
        feed(vm, left = 120.0, leftX = 0.5f, rightX = 0.5f)
        assertEquals(LungePhase.TOP, vm.uiState.phase)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, right = 120.0, leftX = 0.5f, rightX = 0.5f)
        assertEquals(LungePhase.TOP, vm.uiState.phase)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
    }

    @Test
    fun `actual left and right front leg repetitions use Controller recognized counts`() {
        val vm = viewModel()
        start(vm)
        repetition(vm)
        assertEquals(1, vm.uiState.repetitionCount)
        assertEquals(1, vm.uiState.session?.currentSetRepetitions)
        repetition(vm, leftFront = false)
        assertEquals(2, vm.uiState.repetitionCount)
        assertEquals(LungePhase.TOP, vm.uiState.phase)
    }

    @Test
    fun `pause preserves counts and resumed partial completion is baseline only`() {
        val vm = viewModel()
        start(vm)
        repetition(vm)
        feed(vm, 120.0)
        feed(vm, 90.0)
        val stale = frame(120.0)
        val token = vm.capturePoseInput(stale.timestampMs)
        val oldSegment = vm.uiState.session?.measurementSegmentId
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        feed(vm)
        assertEquals(WorkoutSessionProgress.PAUSED, vm.uiState.session?.progress)
        assertEquals(1, vm.uiState.repetitionCount)
        vm.onUserEvent(WorkoutUserEvent.RESUME)
        assertNotEquals(oldSegment, vm.uiState.session?.measurementSegmentId)
        val before = vm.uiState
        vm.onSourcedPoseFrame(stale, token)
        assertEquals(before, vm.uiState)
        feed(vm, 120.0)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        assertEquals(1, vm.uiState.repetitionCount)
        repetition(vm)
        assertEquals(2, vm.uiState.repetitionCount)
    }

    @Test
    fun `rest requires manual next set and new TOP without losing completed repetitions`() {
        val vm = viewModel()
        start(vm)
        repeat(3) { repetition(vm) }
        assertEquals(WorkoutSessionProgress.RESTING, vm.uiState.session?.progress)
        assertEquals(listOf(3), vm.uiState.session?.completedSetRepetitions)
        repetition(vm)
        clock.advance(20_000)
        vm.refreshSessionState()
        assertEquals(WorkoutSessionProgress.RESTING, vm.uiState.session?.progress)
        assertEquals(3, vm.uiState.repetitionCount)
        assertEquals(20_000L, vm.uiState.session?.durationMs)
        assertEquals(WorkoutEventDisposition.APPLIED, vm.onUserEvent(WorkoutUserEvent.START_NEXT_SET)?.disposition)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(2, vm.uiState.session?.currentSetNumber)
        assertEquals(0, vm.uiState.session?.currentSetRepetitions)
        assertEquals(3, vm.uiState.repetitionCount)
        feed(vm, left = 120.0, leftX = 0.5f, rightX = 0.5f)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        repeat(3) { repetition(vm) }
        assertEquals(WorkoutEndReason.GOAL_COMPLETED, vm.uiState.session?.outcome?.reason)
        assertEquals(6, vm.uiState.repetitionCount)
        repetition(vm)
        assertEquals(6, vm.uiState.repetitionCount)
    }

    @Test
    fun `raw callbacks are ignored and duplicate sourced tokens cannot add a second repetition`() {
        val vm = viewModel()
        start(vm)
        listOf(120.0, 90.0, 120.0, 170.0).forEach { angle ->
            val frame = frame(left = angle)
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
    fun `queued callback from the previous session and after clear cannot affect the current UI`() {
        val queue = mutableListOf<() -> Unit>()
        val vm = viewModel(queue)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
        vm.onUserEvent(WorkoutUserEvent.CONFIRM_DISCARD)
        vm.configureSession(RepetitionWorkoutGoal(ExerciseType.LUNGE, 3, 2), clock, testQuality)
        vm.onUserEvent(WorkoutUserEvent.START)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        val store = ViewModelStore()
        store.put("lunge", vm)
        feed(vm, left = 90.0)
        val before = vm.uiState
        store.clear()
        queue.removeAt(0)()
        assertEquals(before, vm.uiState)
        assertNull(vm.capturePoseInput(timestamp + 10))
        assertNull(vm.onUserEvent(WorkoutUserEvent.PAUSE))
    }

    @Test
    fun `active sessions cannot be replaced or reset and wrong exercise goals are rejected`() {
        val vm = viewModel()
        start(vm)
        assertThrows(IllegalStateException::class.java) { vm.reset() }
        assertThrows(IllegalStateException::class.java) {
            vm.configureSession(RepetitionWorkoutGoal(ExerciseType.LUNGE, 1, 1), clock, testQuality)
        }
        assertThrows(IllegalArgumentException::class.java) {
            vm.configureSession(RepetitionWorkoutGoal(ExerciseType.SQUAT, 1, 1), clock, testQuality)
        }
    }

    @Test
    fun `exit cancellation reenters preparation and discard requires confirmation`() {
        val vm = viewModel()
        start(vm)
        repetition(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, vm.uiState.session?.progress)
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
    fun `trusted save results stay separate and confirmed failure requires explicit return`() {
        val vm = viewModel()
        start(vm)
        repetition(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.SAVE_AND_EXIT)
        val attempt = checkNotNull(vm.uiState.session?.saveAttempt)
        val candidate = vm.uiState.session?.saveCandidate
        vm.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.OUTCOME_UNKNOWN)
        vm.onUserEvent(WorkoutUserEvent.RETURN_TO_WORKOUT)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, vm.uiState.session?.progress)
        vm.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        assertSame(candidate, vm.uiState.session?.saveCandidate)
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
