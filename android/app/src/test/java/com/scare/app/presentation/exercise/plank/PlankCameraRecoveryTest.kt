package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.presentation.exercise.session.WorkoutUserEvent.*
import com.scare.app.session.*
import org.junit.Assert.*
import org.junit.Test

class PlankCameraRecoveryTest {
    private val clock = PlankTestClock()
    private val config = PlankSessionConfig(PlankWorkoutGoal(10000, 2))
    private val runtime = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality, config.thresholds), config, 5000)
    private fun feed(error: Boolean = false) {
        val frame = plankFrame(clock.now + 1, error = error)
        runtime.onFrame(frame, runtime.captureInput(frame.timestampMs))
    }
    private fun prepare() { feed(); repeat(5) { clock.now += 1000; feed() } }
    @Test fun `preparation time never enters accepted plank duration`() {
        runtime.onUserEvent(START); prepare()
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)
        clock.now += 1000; feed()
        assertEquals(1000L, runtime.snapshot().acceptedHoldDurationMs)
    }
    @Test fun `incorrect position pauses hold and recovery cannot bridge the missing interval`() {
        runtime.onUserEvent(START); prepare(); clock.now += 1000; feed()
        clock.now += 1000; feed(error = true)
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        clock.now += 400; feed(error = true)
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(1000L, runtime.snapshot().acceptedHoldDurationMs)
        clock.now += 1000; prepare()
        assertEquals(1000L, runtime.snapshot().acceptedHoldDurationMs)
        clock.now += 1000; feed()
        assertEquals(2000L, runtime.snapshot().acceptedHoldDurationMs)
    }
    @Test fun `camera disappearance suspends hold without fabricating time`() {
        runtime.onUserEvent(START); prepare()
        clock.now += 5000
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(CameraReadiness.MISSING, runtime.snapshot().readiness?.level)
        prepare(); assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)
    }
    @Test fun `manual pause is not automatically resumed by camera changes`() {
        runtime.onUserEvent(START); prepare(); runtime.onUserEvent(PAUSE)
        runtime.onUserEvent(CAMERA_CHANGED)
        clock.now += 1000; feed()
        assertEquals(WorkoutSessionProgress.PAUSED, runtime.snapshot().progress)
        runtime.onUserEvent(RESUME); clock.now += 1000; feed()
        assertEquals(5, runtime.snapshot().readiness?.remainingSeconds)
    }
}
