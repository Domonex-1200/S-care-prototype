package com.scare.app.analysis.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameAnalysisResultTest {

    @Test
    fun `repetition exercise result keeps count phase and feedback`() {
        val feedback = PostureFeedback(
            code = TestFeedbackCode.TEST_ERROR,
            severity = FeedbackSeverity.ERROR,
            target = BodyPart.KNEE
        )

        val result = FrameAnalysisResult(
            exerciseType = ExerciseType.SQUAT,
            timestampMs = 1000L,
            trackingStatus = PoseTrackingStatus.TRACKING,
            phase = TestPhase.ACTIVE,
            repetitionCount = 3,
            holdDurationMs = null,
            feedback = listOf(feedback)
        )

        assertEquals(ExerciseType.SQUAT, result.exerciseType)
        assertEquals(1000L, result.timestampMs)
        assertEquals(PoseTrackingStatus.TRACKING, result.trackingStatus)
        assertEquals(TestPhase.ACTIVE, result.phase)
        assertEquals(3, result.repetitionCount)
        assertNull(result.holdDurationMs)
        assertEquals(listOf(feedback), result.feedback)
    }

    @Test
    fun `plank result can use hold duration without repetition count`() {
        val result = FrameAnalysisResult(
            exerciseType = ExerciseType.PLANK,
            timestampMs = 3000L,
            trackingStatus = PoseTrackingStatus.TRACKING,
            phase = TestPhase.ACTIVE,
            repetitionCount = null,
            holdDurationMs = 2000L,
            feedback = emptyList()
        )

        assertNull(result.repetitionCount)
        assertEquals(2000L, result.holdDurationMs)
    }

    private enum class TestPhase : ExercisePhase {
        ACTIVE
    }

    private enum class TestFeedbackCode(
        override val value: String
    ) : FeedbackCode {
        TEST_ERROR("TEST_ERROR")
    }
}