package com.scare.app.presentation.exercise.plank

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.pose.PoseFrame
import com.scare.app.presentation.exercise.session.WorkoutUserEvent.*
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.*
import org.junit.Test

class PlankExerciseViewModelTest {
    private val clock = PlankTestClock()
    private fun vm(queue: MutableList<() -> Unit>? = null) = PlankExerciseViewModel { action ->
        if (queue == null) action() else { queue.add(action); Unit }
    }.also { it.configureSession(clock, plankQuality) }
    private fun feed(vm: PlankExerciseViewModel, frame: PoseFrame) =
        vm.onSourcedPoseFrame(frame, vm.capturePoseInput(frame.timestampMs))

    @Test fun `configuration is READY and sourced frames require START and original token`() {
        val vm = vm()
        assertEquals(WorkoutSessionProgress.READY, vm.uiState.session?.progress)
        assertNull(vm.capturePoseInput(1000))
        vm.onUserEvent(START)
        vm.onSourcedPoseFrame(plankFrame(1000), null)
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, plankFrame(2000))
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        assertEquals(0L, vm.uiState.holdDurationMs)
    }

    @Test fun `UI exposes accepted hold not raw lifetime after resume gap`() {
        val vm = vm()
        vm.onUserEvent(START)
        feed(vm, plankFrame(1000)); feed(vm, plankFrame(2000))
        vm.onUserEvent(PAUSE)
        clock.now = 20000
        vm.refreshSessionState()
        assertEquals(1000L, vm.uiState.holdDurationMs)
        assertEquals(20000L, vm.uiState.session?.durationMs)
        vm.onUserEvent(RESUME)
        feed(vm, plankFrame(20000))
        assertEquals(1000L, vm.uiState.holdDurationMs)
        feed(vm, plankFrame(21000))
        assertEquals(2000L, vm.uiState.holdDurationMs)
        assertEquals(vm.uiState.holdDurationMs, vm.uiState.session?.acceptedHoldDurationMs)
    }

    @Test fun `duplicate sourced and provenance-free callbacks cannot change accepted duration`() {
        val vm = vm()
        vm.onUserEvent(START)
        feed(vm, plankFrame(1000))
        val frame = plankFrame(2000)
        val token = vm.capturePoseInput(2000)
        val before = vm.uiState
        vm.onSourcedPoseFrame(frame, null)
        assertEquals(before, vm.uiState)
        vm.onSourcedPoseFrame(frame, token)
        val after = vm.uiState
        vm.onSourcedPoseFrame(frame, token)
        assertEquals(after, vm.uiState)
        assertEquals(1000L, vm.uiState.holdDurationMs)
    }

    @Test fun `current analyzer feedback is preserved and error stops hold`() {
        val vm = vm()
        vm.onUserEvent(START)
        feed(vm, plankFrame(1000))
        feed(vm, plankFrame(2000, warning = true))
        assertTrue(vm.uiState.feedback.any { it.severity == FeedbackSeverity.WARNING })
        assertEquals(1000L, vm.uiState.holdDurationMs)
        feed(vm, plankFrame(3000, error = true))
        assertTrue(vm.uiState.feedback.any { it.severity == FeedbackSeverity.ERROR })
        assertEquals(1000L, vm.uiState.holdDurationMs)
    }

    @Test fun `queued previous session callback and callback after clear cannot publish`() {
        val queue = mutableListOf<() -> Unit>()
        val vm = vm(queue)
        vm.onUserEvent(START)
        feed(vm, plankFrame(1000))
        vm.onUserEvent(REQUEST_EXIT); vm.onUserEvent(REQUEST_DISCARD); vm.onUserEvent(CONFIRM_DISCARD)
        vm.configureSession(clock, plankQuality)
        vm.onUserEvent(START)
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        feed(vm, plankFrame(2000))
        queue.removeAt(0)()
        assertEquals(WorkoutSessionProgress.MEASURING, vm.uiState.session?.progress)
        feed(vm, plankFrame(3000))
        val before = vm.uiState
        val store = ViewModelStore()
        store.put("plank", vm)
        store.clear()
        queue.removeAt(0)()
        assertEquals(before, vm.uiState)
        assertNull(vm.capturePoseInput(4000))
        assertNull(vm.onUserEvent(PAUSE))
    }

    @Test fun `active session cannot be reconfigured or reset`() {
        val vm = vm()
        vm.onUserEvent(START)
        assertThrows(IllegalStateException::class.java) { vm.configureSession(clock, plankQuality) }
        assertThrows(IllegalStateException::class.java) { vm.reset() }
        vm.onUserEvent(REQUEST_EXIT); vm.onUserEvent(REQUEST_DISCARD); vm.onUserEvent(CONFIRM_DISCARD)
        vm.reset()
        assertNull(vm.uiState.session)
    }

    @Test fun `retained ViewModel is configured once by factory across provider recreation`() {
        var configurations = 0
        val store = ViewModelStore()
        val factory = PlankExerciseViewModelFactory {
            configurations++
            it.configureSession(clock, plankQuality)
        }
        val first = ViewModelProvider(store, factory)[PlankExerciseViewModel::class.java]
        first.onUserEvent(START)
        val retained = ViewModelProvider(store, factory)[PlankExerciseViewModel::class.java]
        assertSame(first, retained)
        assertEquals(1, configurations)
        assertEquals(WorkoutSessionProgress.PREPARING, retained.uiState.session?.progress)
        store.clear()
    }
    @Test fun `analysis timestamp advances only for accepted sourced results not clock refresh`() {
        val vm = vm()
        assertNull(vm.uiState.analysisTimestampMs)
        vm.onUserEvent(START)
        feed(vm, plankFrame(1000))
        assertEquals(1000L, vm.uiState.analysisTimestampMs)
        repeat(5) { clock.now += 250; vm.refreshSessionState() }
        assertEquals(1000L, vm.uiState.analysisTimestampMs)
        feed(vm, plankFrame(2000))
        assertEquals(2000L, vm.uiState.analysisTimestampMs)
        vm.onUserEvent(PAUSE)
        feed(vm, plankFrame(3000))
        assertEquals(2000L, vm.uiState.analysisTimestampMs)
    }
}
