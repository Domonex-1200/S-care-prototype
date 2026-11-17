package com.scare.app.ui.exercise.live

import com.scare.app.R
import com.scare.app.analysis.common.*
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.session.*
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class LiveV2DisplayTest {
    private val clock = object : SessionClock {
        override fun utcNow() = Instant.EPOCH
        override fun monotonicNowMs() = 0L
    }
    private fun state() = WorkoutSessionController(RepetitionWorkoutGoal(ExerciseType.SQUAT, 10, 3), clock).state
    private fun note(code: String, severity: FeedbackSeverity) =
        PostureFeedback(object : FeedbackCode { override val value = code }, severity, null)
    @Test fun actualRepresentativeIsDeterministicErrorFirstAndMatchesSpeechResource() {
        val d = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, listOf(note("squat_knee_inward", FeedbackSeverity.WARNING),
                note("squat_too_shallow", FeedbackSeverity.ERROR)), 123)
        assertEquals("squat_too_shallow", d.speechCommand?.code)
        assertEquals(d.feedback.first().message, d.speechCommand?.message)
        assertEquals(LiveScreenMode.CAMERA, d.mode)
    }
    @Test fun unknownHighestFeedbackDoesNotSpeakADifferentLowerPriorityWarning() {
        val d = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, listOf(note("unknown", FeedbackSeverity.ERROR),
                note("squat_knee_inward", FeedbackSeverity.WARNING)), 1)
        assertNull(d.speechCommand)
    }
    @Test fun noFeedbackDoesNotInventPositiveCoaching() {
        val d = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, emptyList(), 1)
        assertNull(d.speechCommand)
        assertEquals(R.string.live_measuring, d.status)
    }
    @Test fun inactiveStatesAndTrackingLossNeverOfferPostureSpeech() {
        WorkoutSessionProgress.entries.filter { it != WorkoutSessionProgress.MEASURING }.forEach {
            assertNull(repetitionLiveDisplay(state().copy(progress = it), PoseTrackingStatus.TRACKING,
                listOf(note("squat_too_shallow", FeedbackSeverity.ERROR)), 1).speechCommand)
        }
        listOf(null, PoseTrackingStatus.NO_POSE, PoseTrackingStatus.LOW_CONFIDENCE).forEach {
            assertNull(repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING), it,
                listOf(note("squat_too_shallow", FeedbackSeverity.ERROR)), 1).speechCommand)
        }
    }
    @Test fun durationRefreshCannotChangeFrameIdentityAndRestUsesManualNextMetrics() {
        val source = state().copy(progress = WorkoutSessionProgress.MEASURING, measurementSegmentId = 1)
        val a = repetitionLiveDisplay(source, null, emptyList(), 10)
        val b = repetitionLiveDisplay(source.copy(durationMs = 9999), null, emptyList(), 10)
        assertEquals(a.analysisFrameKey, b.analysisFrameKey)
        assertNotEquals(a.analysisFrameKey, repetitionLiveDisplay(source, null, emptyList(), 11).analysisFrameKey)
        val rest = repetitionLiveDisplay(source.copy(progress = WorkoutSessionProgress.RESTING, completedSetRepetitions = listOf(10)), null, emptyList())
        assertEquals(listOf("10", "1 / 3", "2 / 3"), rest.primaryMetrics.map { it.value })
        assertEquals(LiveScreenMode.STATE_PANEL, rest.mode)
    }
    @Test fun plankV2UsesCurrentAcceptedTimeAsTimerAndNeverRepetitions() {
        val d = plankLiveDisplay(PlankSessionState(progress = WorkoutSessionProgress.MEASURING,
            config = PlankSessionConfig(PlankWorkoutGoal(30000, 3)), currentSetNumber = 2,
            currentSetHoldDurationMs = 25000, acceptedHoldDurationMs = 55000), PoseTrackingStatus.TRACKING, emptyList(), 42)
        assertEquals("00:25", d.plankTimer)
        assertEquals(listOf("00:25", "00:30", "2 / 3"), d.primaryMetrics.map { it.value })
        assertTrue(d.primaryMetrics.all { it.unit == null })
    }
}
