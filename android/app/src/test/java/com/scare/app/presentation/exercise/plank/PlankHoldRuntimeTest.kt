package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.pose.PoseFrame
import com.scare.app.presentation.exercise.session.WorkoutUserEvent.*
import com.scare.app.session.WorkoutEventDisposition
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.session.PlankWorkoutGoal
import org.junit.Assert.*
import org.junit.Test

class PlankHoldRuntimeTest {
    private val clock = PlankTestClock()
    private val runtime = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality))
    private fun start() { runtime.onUserEvent(START) }
    private fun feed(frame: PoseFrame) = runtime.onFrame(frame, runtime.captureInput(frame.timestampMs))
    private fun accepted() = runtime.snapshot().acceptedHoldDurationMs

    @Test fun `READY rejects analysis and requires explicit start`() {
        assertEquals(WorkoutSessionProgress.READY, runtime.snapshot().progress)
        assertNull(runtime.snapshot().startedAt)
        assertNull(runtime.captureInput(1))
        assertEquals(WorkoutEventDisposition.REJECTED, runtime.onUserEvent(RESUME))
        start()
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(clock.utc, runtime.snapshot().startedAt)
    }

    @Test fun `first valid is baseline and subsequent good frames add pose deltas`() {
        start()
        feed(plankFrame(1000))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        assertEquals(0L, accepted())
        feed(plankFrame(2500))
        assertEquals(1500L, accepted())
        feed(plankFrame(3000))
        assertEquals(2000L, accepted())
        assertEquals(0L, runtime.snapshot().durationMs) // Independent session clock.
    }

    @Test fun `five seconds of prep contribute zero to a three second hold and a brief loss adds no time`() {
        val config = PlankSessionConfig(PlankWorkoutGoal(3_000L, 1), PlankThresholds.INITIAL, 450L)
        val session = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality), config, 5_000L, 3_000L)
        session.onUserEvent(START)
        fun frame(time: Long, missing: Boolean = false): Long? {
            clock.now = time
            val pose = plankFrame(time)
            val input = if (missing) pose.copy(points = emptyMap()) else pose
            return session.onFrame(input, session.captureInput(time))?.holdDurationMs
        }
        for (time in 0L until 5_000L step 200L) {
            assertEquals(0L, frame(time))
            assertEquals(WorkoutSessionProgress.PREPARING, session.snapshot().progress)
        }
        assertEquals(0L, frame(5_000))
        assertEquals(WorkoutSessionProgress.MEASURING, session.snapshot().progress)
        assertEquals(200L, frame(5_200))
        assertEquals(200L, frame(5_400, missing = true))
        assertEquals(WorkoutSessionProgress.MEASURING, session.snapshot().progress)
        assertEquals(200L, frame(5_600))
        for (time in 5_800L..8_400L step 200L) frame(time)
        assertEquals(3_000L, session.snapshot().acceptedHoldDurationMs)
        assertEquals(WorkoutSessionProgress.FINISHED, session.snapshot().progress)
    }

    @Test fun `warning posture is valid according to existing analyzer`() {
        start()
        feed(plankFrame(1000))
        val result = checkNotNull(feed(plankFrame(2000, warning = true)))
        assertTrue(result.feedback.any { it.severity == FeedbackSeverity.WARNING })
        assertFalse(result.feedback.any { it.severity == FeedbackSeverity.ERROR })
        assertEquals(1000L, accepted())
    }

    @Test fun `error cuts anchor and recovery first valid is baseline`() {
        start()
        feed(plankFrame(1000)); feed(plankFrame(2000))
        val error = checkNotNull(feed(plankFrame(5000, error = true)))
        assertTrue(error.feedback.any { it.severity == FeedbackSeverity.ERROR })
        assertEquals(1000L, accepted())
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        feed(plankFrame(9000))
        assertEquals(1000L, accepted())
        feed(plankFrame(10000))
        assertEquals(2000L, accepted())
    }

    @Test fun `invalid first frame keeps preparing until valid baseline`() {
        start()
        feed(plankFrame(1000, error = true))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        feed(plankFrame(5000))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        assertEquals(0L, accepted())
    }

    @Test fun `no pose cuts anchor and recovery excludes tracking gap`() {
        start()
        feed(plankFrame(1000)); feed(plankFrame(2000))
        assertEquals(PoseTrackingStatus.NO_POSE, feed(plankFrame(5000).copy(points = emptyMap()))?.trackingStatus)
        assertEquals(1000L, accepted())
        feed(plankFrame(9000)); assertEquals(1000L, accepted())
        feed(plankFrame(10000)); assertEquals(2000L, accepted())
    }

    @Test fun `low confidence cuts anchor and recovery excludes tracking gap`() {
        start()
        feed(plankFrame(1000)); feed(plankFrame(2000))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, feed(plankFrame(5000, confidence = 0.1f))?.trackingStatus)
        assertEquals(1000L, accepted())
        feed(plankFrame(9000)); assertEquals(1000L, accepted())
        feed(plankFrame(10000)); assertEquals(2000L, accepted())
    }

    @Test fun `pause gap stays only in raw analyzer lifetime and never in accepted hold`() {
        start()
        feed(plankFrame(1000)); feed(plankFrame(2000))
        runtime.onUserEvent(PAUSE)
        assertNull(runtime.captureInput(10000))
        clock.now = 18000
        assertEquals(18000L, runtime.snapshot().durationMs)
        assertEquals(1000L, accepted())
        runtime.onUserEvent(RESUME)
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        val raw = feed(plankFrame(20000))
        assertEquals(19000L, raw?.holdDurationMs) // Analyzer was NOT reset or given fake frames.
        assertEquals(1000L, accepted())
        feed(plankFrame(21000)); assertEquals(2000L, accepted())
    }

    @Test fun `resume invalid frame still requires a valid baseline`() {
        start(); feed(plankFrame(1000)); feed(plankFrame(2000))
        runtime.onUserEvent(PAUSE); runtime.onUserEvent(RESUME)
        feed(plankFrame(10000, error = true))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        feed(plankFrame(15000)); assertEquals(1000L, accepted())
        feed(plankFrame(16000)); assertEquals(2000L, accepted())
    }

    @Test fun `old segment callbacks cannot seed a resumed baseline`() {
        start(); feed(plankFrame(1000))
        val old = runtime.captureInput(2000)
        runtime.onUserEvent(PAUSE); runtime.onUserEvent(RESUME)
        assertNull(runtime.onFrame(plankFrame(2000), old))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        feed(plankFrame(3000)); assertEquals(0L, accepted())
    }

    @Test fun `previous session and unknown provenance are ignored`() {
        start()
        val other = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality))
        other.onUserEvent(START)
        assertNull(runtime.onFrame(plankFrame(1000), other.captureInput(1000)))
        assertNull(runtime.onFrame(plankFrame(1000), null))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
    }

    @Test fun `duplicate reverse and modified metadata cannot analyze twice`() {
        start()
        val first = checkNotNull(runtime.captureInput(1000))
        val second = checkNotNull(runtime.captureInput(2000))
        assertNull(runtime.onFrame(plankFrame(2000), second.copy(sequenceNumber = 99)))
        assertNull(runtime.onFrame(plankFrame(2001), second))
        assertNotNull(runtime.onFrame(plankFrame(2000), second))
        assertNull(runtime.onFrame(plankFrame(2000), second))
        assertNull(runtime.onFrame(plankFrame(1000), first))
        assertNull(runtime.captureInput(2000))
        assertNull(runtime.captureInput(1500))
        feed(plankFrame(3000)); assertEquals(1000L, accepted())
    }

    @Test fun `missing callbacks are bounded and evicted input cannot seed baseline`() {
        start()
        val old = runtime.captureInput(1)
        for (time in 2L..65L) runtime.captureInput(time)
        assertNull(runtime.onFrame(plankFrame(1), old))
        feed(plankFrame(1000)); assertEquals(0L, accepted())
    }

    @Test fun `close blocks captured callbacks capture and events`() {
        start(); feed(plankFrame(1000))
        val token = runtime.captureInput(2000)
        runtime.close(); runtime.close()
        val before = runtime.snapshot()
        clock.now = 5000
        assertNull(runtime.onFrame(plankFrame(2000), token))
        assertNull(runtime.captureInput(3000))
        assertEquals(WorkoutEventDisposition.IGNORED, runtime.onUserEvent(PAUSE))
        assertEquals(before, runtime.snapshot())
    }

    @Test fun `exit confirmation blocks analysis and continue always rebaselines`() {
        start(); feed(plankFrame(1000)); feed(plankFrame(2000))
        val old = runtime.captureInput(3000)
        runtime.onUserEvent(REQUEST_EXIT)
        clock.now = 5000
        assertNull(runtime.captureInput(4000))
        assertNull(runtime.onFrame(plankFrame(3000), old))
        assertEquals(5000L, runtime.snapshot().durationMs)
        runtime.onUserEvent(CONTINUE_WORKOUT)
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        feed(plankFrame(10000)); assertEquals(1000L, accepted())
        feed(plankFrame(11000)); assertEquals(2000L, accepted())
    }

    @Test fun `exit cancellation returns a paused session to paused`() {
        start(); runtime.onUserEvent(PAUSE); runtime.onUserEvent(REQUEST_EXIT)
        runtime.onUserEvent(REQUEST_DISCARD); runtime.onUserEvent(CANCEL_DISCARD)
        assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, runtime.snapshot().progress)
        runtime.onUserEvent(CONTINUE_WORKOUT)
        assertEquals(WorkoutSessionProgress.PAUSED, runtime.snapshot().progress)
        assertNull(runtime.captureInput(1000))
    }

    @Test fun `discard freezes elapsed and preserves accepted hold while delayed results are ignored`() {
        start(); feed(plankFrame(1000)); feed(plankFrame(2000))
        val old = runtime.captureInput(3000)
        runtime.onUserEvent(REQUEST_EXIT); runtime.onUserEvent(REQUEST_DISCARD)
        clock.now = 7000
        clock.utc = clock.utc.plusSeconds(7)
        runtime.onUserEvent(CONFIRM_DISCARD)
        val final = runtime.snapshot()
        assertEquals(ExerciseSessionStatus.CANCELLED, final.sessionStatus)
        assertEquals(WorkoutSessionProgress.FINISHED, final.progress)
        assertEquals(1000L, final.acceptedHoldDurationMs)
        assertEquals(7000L, final.durationMs)
        clock.now = 10000
        assertNull(runtime.onFrame(plankFrame(3000), old))
        assertEquals(WorkoutEventDisposition.IGNORED, runtime.onUserEvent(CONFIRM_DISCARD))
        assertEquals(final, runtime.snapshot())
    }

    @Test fun `no automatic goals sets rests or save support are invented`() {
        start(); feed(plankFrame(1000)); feed(plankFrame(1000000))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        listOf(START_NEXT_SET, SAVE_AND_EXIT, RETRY_SAVE, RETURN_TO_WORKOUT, RESUME, START, CONFIRM_DISCARD)
            .forEach { assertEquals(WorkoutEventDisposition.REJECTED, runtime.onUserEvent(it)) }
    }

    @Test fun `wall clock changes never affect elapsed and ready time is excluded`() {
        clock.now = 1000
        assertEquals(0L, runtime.snapshot().durationMs)
        start()
        clock.now = 2000
        clock.utc = clock.utc.minusSeconds(3600)
        assertEquals(1000L, runtime.snapshot().durationMs)
        assertEquals(java.time.Instant.EPOCH, runtime.snapshot().startedAt)
    }
}
