package com.scare.app.session

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkoutSessionTimingTest {
    @Test
    fun `rest exit freezes completed sets and records elapsed active and active with rest separately`() {
        val f = SessionTestFixture(repetitions = 2, sets = 3)
        f.controller.start()
        f.clock.advance(5_000)
        f.emit(0)
        f.clock.advance(1_000)
        f.emit(1)
        f.clock.advance(1_000)
        f.emit(2)
        f.clock.advance(30_000)
        f.controller.requestExit()
        assertEquals(true, f.state.canSaveCompletedSetsOnExit)
        f.clock.advance(2_000)
        f.controller.confirmRestExit()
        val outcome = checkNotNull(f.state.outcome)
        assertEquals(WorkoutEndReason.REST_EXIT, outcome.reason)
        assertEquals(listOf(2), outcome.completedSetRepetitions)
        assertEquals(3, outcome.goal.setCount)
        assertEquals(WorkoutPhaseTiming(39_000, 2_000, 32_000), outcome.timing)
    }
    @Test
    fun `start event captures UTC and includes initial TOP preparation time`() {
        val f = SessionTestFixture()
        f.clock.advance(5_000)
        assertEquals(0L, f.state.durationMs)
        assertNull(f.state.startedAt)
        val start = f.clock.utc
        f.controller.start()
        f.clock.advance(2_000)
        assertEquals(start, f.state.startedAt)
        assertEquals(2_000L, f.state.durationMs)
        f.emit(0)
        assertEquals(start, f.state.startedAt)
        assertEquals(2_000L, f.state.durationMs)
    }

    @Test
    fun `pause rest and exit confirmation all include elapsed time`() {
        val f = SessionTestFixture(repetitions = 1)
        f.start()
        f.controller.pause()
        f.clock.advance(2_000)
        assertEquals(2_000L, f.state.durationMs)
        f.controller.resume()
        f.emit(0)
        f.emit(1)
        f.clock.advance(3_000)
        assertEquals(5_000L, f.state.durationMs)
        f.controller.requestExit()
        f.clock.advance(4_000)
        assertEquals(9_000L, f.state.durationMs)
    }

    @Test
    fun `save candidate time stays fixed while live session and unknown wait continue`() {
        val f = SessionTestFixture()
        f.start()
        f.clock.advance(1_000)
        f.save()
        val candidate = checkNotNull(f.state.saveCandidate)
        f.clock.advance(2_000)
        assertEquals(3_000L, f.state.durationMs)
        assertEquals(1_000L, candidate.durationMs)
        f.resolve(WorkoutSaveStatus.OUTCOME_UNKNOWN)
        f.clock.advance(3_000)
        assertEquals(6_000L, f.state.durationMs)
        assertEquals(1_000L, candidate.durationMs)
        f.resolve(WorkoutSaveStatus.SAVED)
        assertEquals(candidate.endedAt, f.state.endedAt)
        assertEquals(1_000L, f.state.durationMs)
        f.clock.advance(50_000)
        assertEquals(1_000L, f.state.durationMs)
    }

    @Test
    fun `failed save and choice waiting time remains part of resumed session`() {
        val f = SessionTestFixture()
        f.start()
        val start = f.state.startedAt
        f.clock.advance(1_000)
        f.save()
        f.clock.advance(2_000)
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.clock.advance(3_000)
        f.controller.returnToWorkout()
        assertEquals(start, f.state.startedAt)
        assertEquals(6_000L, f.state.durationMs)
        f.clock.advance(4_000)
        f.emit(0)
        assertEquals(10_000L, f.state.durationMs)
        f.save()
        assertEquals(10_000L, f.state.saveCandidate?.durationMs)
    }

    @Test
    fun `UTC changes and analysis timestamps do not determine elapsed duration`() {
        val f = SessionTestFixture()
        f.controller.start()
        val start = f.state.startedAt
        f.clock.utc = Instant.parse("2020-01-01T00:00:00Z")
        f.clock.monotonicMs += 123
        f.emit(0, timestamp = 1_000_000)
        f.emit(1, timestamp = 2_000_000)
        assertEquals(123L, f.state.durationMs)
        assertEquals(start, f.state.startedAt)
        f.save()
        assertEquals(f.clock.utc, f.state.saveCandidate?.endedAt)
        assertEquals(123L, f.state.saveCandidate?.durationMs)
    }

    @Test
    fun `normal completion freezes time and subsequent events cannot change it`() {
        val f = SessionTestFixture(repetitions = 1, sets = 1)
        f.start()
        f.clock.advance(400)
        f.emit(1)
        val final = f.state
        f.clock.advance(5_000)
        f.controller.pause()
        f.controller.resume()
        f.controller.startNextSet()
        f.controller.requestExit()
        f.emit(2)
        assertEquals(final, f.state)
        assertEquals(400L, f.state.durationMs)
    }

    @Test
    fun `discard freezes confirmation time rather than request time`() {
        val f = SessionTestFixture()
        f.controller.start()
        f.controller.requestExit()
        f.controller.requestDiscard()
        f.clock.advance(900)
        f.controller.confirmDiscard()
        val end = f.state.endedAt
        f.clock.advance(10_000)
        assertEquals(900L, f.state.durationMs)
        assertEquals(end, f.state.endedAt)
        assertNull(f.state.outcome?.toSummary())
    }

    @Test
    fun `monotonic clock regression is reported rather than silently changing time`() {
        val f = SessionTestFixture()
        f.controller.start()
        f.clock.advance(100)
        assertEquals(100L, f.state.durationMs)
        f.clock.monotonicMs -= 1
        assertThrows(IllegalStateException::class.java) { f.state }
    }
}
