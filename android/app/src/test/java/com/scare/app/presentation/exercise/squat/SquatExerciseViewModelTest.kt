package com.scare.app.presentation.exercise.squat

import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.analysis.squat.SquatPhase
import com.scare.app.presentation.exercise.session.RepetitionPoseFixture
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.testQuality
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.WorkoutEventDisposition
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SquatExerciseViewModelTest {
    private val clock = FakeSessionClock()
    private var time = 0L

    private fun viewModel(queue: MutableList<() -> Unit>? = null) = SquatExerciseViewModel(
        SquatAnalyzer(testQuality),
        dispatchResult = { action -> if (queue == null) action() else { queue.add(action); Unit } }
    ).also { it.configureSession(RepetitionWorkoutGoal(ExerciseType.SQUAT, 1, 2), clock, testQuality) }

    private fun feed(vm: SquatExerciseViewModel, angle: Double = 170.0) {
        time += 10
        val frame = RepetitionPoseFixture.knees(time, angle)
        vm.onSourcedPoseFrame(frame, vm.capturePoseInput(time))
    }

    private fun repetition(vm: SquatExerciseViewModel) {
        listOf(120.0, 90.0, 120.0, 170.0).forEach { feed(vm, it) }
    }

    @Test
    fun `three completed repetitions advance manually to set two and require a new TOP`() {
        val vm = SquatExerciseViewModel(SquatAnalyzer(testQuality), dispatchResult = { it() })
        vm.configureSession(RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 2), clock, testQuality)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        repeat(3) { repetition(vm) }
        assertEquals(WorkoutSessionProgress.RESTING, vm.uiState.session?.progress)
        assertEquals(1, vm.uiState.session?.currentSetNumber)
        assertEquals(listOf(3), vm.uiState.session?.completedSetRepetitions)
        assertEquals(3, vm.uiState.repetitionCount)
        val oldFrame = RepetitionPoseFixture.knees(time + 10, 90.0)
        assertNull(vm.capturePoseInput(oldFrame.timestampMs))
        val transition = vm.onUserEvent(WorkoutUserEvent.START_NEXT_SET)
        assertEquals(WorkoutEventDisposition.APPLIED, transition?.disposition)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(2, vm.uiState.session?.currentSetNumber)
        assertEquals(0, vm.uiState.session?.currentSetRepetitions)
        assertEquals(3, vm.uiState.session?.totalRepetitions)
        assertEquals(listOf(3), vm.uiState.session?.completedSetRepetitions)
        feed(vm, 90.0)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(3, vm.uiState.repetitionCount)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        assertEquals(3, vm.uiState.repetitionCount)
    }

    @Test
    fun `explicit START waits for actual TOP and raw callbacks cannot double count sourced repetitions`() {
        val vm = viewModel()
        assertEquals(WorkoutSessionProgress.READY, vm.uiState.session?.progress)
        assertNull(vm.uiState.session?.startedAt)
        vm.onUserEvent(WorkoutUserEvent.START)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, 90.0)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        listOf(120.0, 90.0, 120.0, 170.0).forEach { angle ->
            time += 10
            val frame = RepetitionPoseFixture.knees(time, angle)
            val before = vm.uiState
            vm.onPoseFrame(frame)
            assertEquals(before, vm.uiState)
            vm.onSourcedPoseFrame(frame, vm.capturePoseInput(time))
        }
        assertEquals(1, vm.uiState.repetitionCount)
        assertEquals(listOf(1), vm.uiState.session?.completedSetRepetitions)
        assertEquals(WorkoutSessionProgress.RESTING, vm.uiState.session?.progress)
    }

    @Test
    fun `user events and real squat analysis expose recognized session counts`() {
        val vm = viewModel()
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        repetition(vm)
        assertEquals(1, vm.uiState.repetitionCount)
        assertEquals(SquatPhase.TOP, vm.uiState.phase)
        assertEquals(WorkoutSessionProgress.RESTING, vm.uiState.session?.progress)
        repetition(vm)
        assertEquals(1, vm.uiState.repetitionCount)
        vm.onUserEvent(WorkoutUserEvent.START_NEXT_SET)
        feed(vm)
        repetition(vm)
        assertEquals(2, vm.uiState.repetitionCount)
        assertEquals(WorkoutSessionProgress.FINISHED, vm.uiState.session?.progress)
    }

    @Test
    fun `queued pre pause frame cannot be relabeled on resume`() {
        val queue = mutableListOf<() -> Unit>()
        val vm = viewModel(queue)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        queue.removeAt(0)()
        feed(vm, 90.0)
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        vm.onUserEvent(WorkoutUserEvent.RESUME)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertEquals(0, vm.uiState.repetitionCount)
        feed(vm)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
    }

    @Test
    fun `session replacement rejects previous session queued callback`() {
        val queue = mutableListOf<() -> Unit>()
        val vm = viewModel(queue)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
        vm.onUserEvent(WorkoutUserEvent.CONFIRM_DISCARD)
        vm.configureSession(RepetitionWorkoutGoal(ExerciseType.SQUAT, 1, 2), clock, testQuality)
        vm.onUserEvent(WorkoutUserEvent.START)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertNull(vm.uiState.phase)
        feed(vm)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
    }

    @Test
    fun `cleared ViewModel ignores queued results events and capture`() {
        val queue = mutableListOf<() -> Unit>()
        val vm = viewModel(queue)
        val store = ViewModelStore()
        store.put("squat", vm)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        val before = vm.uiState
        store.clear()
        queue.removeAt(0)()
        assertEquals(before, vm.uiState)
        assertNull(vm.capturePoseInput(100))
        assertNull(vm.onUserEvent(WorkoutUserEvent.RESUME))
    }

    @Test
    fun `save results are separate from user choices and failures require return choice`() {
        val vm = viewModel()
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.CONTINUE_WORKOUT)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.SAVE_AND_EXIT)
        val attempt = checkNotNull(vm.uiState.session?.saveAttempt)
        vm.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.OUTCOME_UNKNOWN)
        vm.onUserEvent(WorkoutUserEvent.RETURN_TO_WORKOUT)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, vm.uiState.session?.progress)
        assertThrows(IllegalStateException::class.java) {
            vm.configureSession(RepetitionWorkoutGoal(ExerciseType.SQUAT, 1, 2), clock, testQuality)
        }
        vm.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        assertEquals(WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE, vm.uiState.session?.progress)
        vm.onUserEvent(WorkoutUserEvent.RETRY_SAVE)
        val retry = checkNotNull(vm.uiState.session?.saveAttempt)
        vm.acceptSaveResult(retry.candidateId, retry.requestId, WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        vm.onUserEvent(WorkoutUserEvent.RETURN_TO_WORKOUT)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
    }

    @Test
    fun `unsourced preview callback cannot mutate an active session`() {
        val vm = viewModel()
        vm.onUserEvent(WorkoutUserEvent.START)
        vm.onPoseFrame(RepetitionPoseFixture.knees(10))
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        assertNull(vm.uiState.phase)
        feed(vm)
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
    }

    @Test
    fun `pause resume and discard confirmation user events require no Compose screen`() {
        val vm = viewModel()
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        assertEquals(WorkoutSessionProgress.PAUSED, vm.uiState.session?.progress)
        vm.onUserEvent(WorkoutUserEvent.RESUME)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
        vm.onUserEvent(WorkoutUserEvent.CANCEL_DISCARD)
        assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, vm.uiState.session?.progress)
        vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
        vm.onUserEvent(WorkoutUserEvent.CONFIRM_DISCARD)
        assertEquals(WorkoutSessionProgress.FINISHED, vm.uiState.session?.progress)
    }

    @Test
    fun `clock refresh during pause and rest updates snapshots without extra completion events`() {
        val vm = viewModel()
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        clock.advance(1_000)
        vm.refreshSessionState()
        assertEquals(1_000L, vm.uiState.session?.durationMs)
        vm.onUserEvent(WorkoutUserEvent.RESUME)
        feed(vm)
        repetition(vm)
        val transition = vm.lastSessionTransition
        clock.advance(2_000)
        vm.refreshSessionState()
        assertEquals(3_000L, vm.uiState.session?.durationMs)
        assertEquals(transition, vm.lastSessionTransition)
        assertEquals(1, vm.uiState.repetitionCount)
    }

    @Test
    fun `legacy preview behavior remains available before any session configuration`() {
        val vm = SquatExerciseViewModel(SquatAnalyzer(testQuality), dispatchResult = { it() })
        vm.onPoseFrame(RepetitionPoseFixture.knees(10))
        assertEquals(SquatPhase.TOP, vm.uiState.phase)
        assertNull(vm.uiState.session)
        vm.reset()
        assertNull(vm.uiState.phase)
    }
    @Test fun `analysis timestamp advances only for accepted sourced results not clock refresh`() {
        val vm = viewModel()
        assertNull(vm.uiState.analysisTimestampMs)
        vm.onUserEvent(WorkoutUserEvent.START)
        feed(vm)
        val first = time
        assertEquals(first, vm.uiState.analysisTimestampMs)
        repeat(5) { vm.refreshSessionState() }
        assertEquals(first, vm.uiState.analysisTimestampMs)
        feed(vm)
        assertEquals(time, vm.uiState.analysisTimestampMs)
        val accepted = vm.uiState.analysisTimestampMs
        vm.onUserEvent(WorkoutUserEvent.PAUSE)
        feed(vm)
        assertEquals(accepted, vm.uiState.analysisTimestampMs)
    }
}
