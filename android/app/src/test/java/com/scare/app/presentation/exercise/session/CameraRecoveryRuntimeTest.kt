package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.pose.PoseFrame
import com.scare.app.session.*
import org.junit.Assert.*
import org.junit.Test

class CameraRecoveryRuntimeTest {
    private fun ready(f: WorkoutRuntimeFixture) {
        f.feed()
        repeat(5) { f.clock.advance(1000); f.feed() }
    }
    @Test fun `all repetition exercises wait five seconds without accepting preparation reps`() {
        for (type in listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP)) {
            val f = WorkoutRuntimeFixture(type = type, preparationDelayMs = 5000)
            f.runtime.onUserEvent(WorkoutUserEvent.START)
            f.feed()
            repeat(4) {
                f.clock.advance(1000); f.feed()
                assertEquals(type.name, WorkoutSessionProgress.PREPARING, f.state.progress)
                assertEquals(0, f.state.totalRepetitions)
            }
            f.clock.advance(1000); f.feed()
            assertEquals(type.name, WorkoutSessionProgress.MEASURING, f.state.progress)
        }
    }
    @Test fun `tracking recovery retains accepted reps invalidates queued frames and restarts countdown`() {
        val f = WorkoutRuntimeFixture(preparationDelayMs = 5000)
        f.runtime.onUserEvent(WorkoutUserEvent.START); ready(f); f.repetition()
        assertEquals(1, f.state.totalRepetitions)
        val old = f.frame(); val queued = f.runtime.captureInput(old.timestampMs)
        val missing = PoseFrame(f.frame().timestampMs, emptyMap(), 1000, 1000)
        f.clock.advance(1_300)
        f.runtime.onFrame(missing, f.runtime.captureInput(missing.timestampMs))
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(CameraReadiness.MISSING, f.state.readiness?.level)
        assertTrue(f.state.readiness?.recovering == true)
        assertNull(f.runtime.onFrame(old, queued))
        ready(f)
        assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
        assertEquals(1, f.state.totalRepetitions)
    }
    @Test fun `camera switch while measuring restarts preparation without dropping reps`() {
        val f = WorkoutRuntimeFixture(preparationDelayMs = 5000)
        f.runtime.onUserEvent(WorkoutUserEvent.START); ready(f); f.repetition()
        f.runtime.onUserEvent(WorkoutUserEvent.CAMERA_CHANGED)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(1, f.state.totalRepetitions)
        f.feed(); assertEquals(5, f.state.readiness?.remainingSeconds)
    }
    @Test fun `manual pause stays paused even when camera recovers`() {
        val f = WorkoutRuntimeFixture(preparationDelayMs = 5000)
        f.runtime.onUserEvent(WorkoutUserEvent.START); ready(f)
        f.runtime.onUserEvent(WorkoutUserEvent.PAUSE)
        repeat(8) { f.clock.advance(1000); assertNull(f.feed()) }
        f.runtime.onUserEvent(WorkoutUserEvent.CAMERA_CHANGED)
        assertEquals(WorkoutSessionProgress.PAUSED, f.state.progress)
        f.runtime.onUserEvent(WorkoutUserEvent.RESUME)
        f.feed(); assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(5, f.state.readiness?.remainingSeconds)
    }
    @Test fun `silent camera watchdog rejects old inference and requires fresh preparation`() {
        val f = WorkoutRuntimeFixture(preparationDelayMs = 5000)
        f.runtime.onUserEvent(WorkoutUserEvent.START); ready(f)
        val delayed = f.frame(); val token = f.runtime.captureInput(delayed.timestampMs)
        f.clock.advance(2100)
        assertNull(f.runtime.onFrame(delayed, token))
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        ready(f); assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
        assertEquals(0, f.state.totalRepetitions)
    }
    @Test fun `moving out of starting position resets countdown`() {
        val f = WorkoutRuntimeFixture(preparationDelayMs = 5000)
        f.runtime.onUserEvent(WorkoutUserEvent.START); f.feed()
        f.clock.advance(1000); f.feed()
        f.clock.advance(1000); f.feed(90.0)
        assertEquals(CameraReadiness.ADJUST, f.state.readiness?.level)
        f.clock.advance(1000); f.feed()
        assertEquals(5, f.state.readiness?.remainingSeconds)
        assertEquals(0, f.state.totalRepetitions)
    }
}
