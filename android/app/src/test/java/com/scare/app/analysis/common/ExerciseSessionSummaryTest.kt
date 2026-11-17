package com.scare.app.analysis.common

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExerciseSessionSummaryTest {

    @Test
    fun `repetition exercise summary keeps UTC instants and repetition count`() {
        val startedAt = Instant.parse("2026-10-13T12:00:00Z")
        val endedAt = Instant.parse("2026-10-13T12:01:00Z")

        val summary = ExerciseSessionSummary(
            exerciseType = ExerciseType.SQUAT,
            startedAt = startedAt,
            endedAt = endedAt,
            durationMs = 60_000L,
            repetitionCount = 10,
            holdDurationMs = null,
            score = null,
            feedbackCodes = emptyList()
        )

        assertEquals(startedAt, summary.startedAt)
        assertEquals(endedAt, summary.endedAt)
        assertEquals(60_000L, summary.durationMs)
        assertEquals(10, summary.repetitionCount)
        assertNull(summary.holdDurationMs)
    }

    @Test
    fun `plank summary keeps hold duration without repetition count`() {
        val summary = ExerciseSessionSummary(
            exerciseType = ExerciseType.PLANK,
            startedAt = Instant.parse("2026-10-13T12:00:00Z"),
            endedAt = Instant.parse("2026-10-13T12:00:30Z"),
            durationMs = 30_000L,
            repetitionCount = null,
            holdDurationMs = 30_000L,
            score = null,
            feedbackCodes = emptyList()
        )

        assertNull(summary.repetitionCount)
        assertEquals(30_000L, summary.holdDurationMs)
    }
}