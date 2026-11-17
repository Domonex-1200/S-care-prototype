package com.scare.app.session

import com.scare.app.analysis.common.ExerciseSessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkoutSessionSavingTest {
    @Test
    fun `saving freezes a candidate but not the workout lifecycle`() {
        val f = SessionTestFixture()
        assertNull(f.state.saveAttempt)
        f.start()
        f.emit(1)
        val oldSegment = checkNotNull(f.state.measurementSegmentId)
        f.save()
        assertEquals(ExerciseSessionStatus.ACTIVE, f.state.sessionStatus)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, f.state.progress)
        assertEquals(WorkoutSaveStatus.IN_FLIGHT, f.state.saveAttempt?.status)
        assertEquals(1, f.state.saveCandidate?.totalRepetitions)
        assertNull(f.state.outcome)
        assertNull(f.state.endedAt)
        assertNull(f.state.measurementSegmentId)
        f.emit(2, segment = oldSegment)
        assertEquals(1, f.state.totalRepetitions)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.saveAndExit().disposition)
    }

    @Test
    fun `success finalizes a partial saved result exactly once`() {
        val f = SessionTestFixture()
        f.start()
        f.emit(1)
        val attempt = f.save()
        val saved = f.resolve(WorkoutSaveStatus.SAVED)
        assertEquals(WorkoutEndReason.PARTIAL_RECORD_SAVED, saved.outcome?.reason)
        assertEquals(ExerciseSessionStatus.CANCELLED, f.state.sessionStatus)
        assertEquals(WorkoutSessionProgress.FINISHED, f.state.progress)
        assertEquals(attempt.candidateId, saved.outcome?.candidateId)
        assertEquals(attempt.requestId, saved.outcome?.savedRequestId)
        assertEquals(1, saved.outcome?.toSummary()?.repetitionCount)
        assertNull(f.resolve(WorkoutSaveStatus.SAVED).outcome)
        assertEquals(WorkoutEventDisposition.IGNORED, f.emit(2).disposition)
        assertEquals(1, f.state.totalRepetitions)
    }

    @Test
    fun `confirmed failure waits for user choice without invalidating candidate`() {
        val f = SessionTestFixture()
        f.start()
        f.emit(1)
        f.save()
        val candidate = f.state.saveCandidate
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        assertEquals(WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE, f.state.progress)
        assertEquals(ExerciseSessionStatus.ACTIVE, f.state.sessionStatus)
        assertSame(candidate, f.state.saveCandidate)
        assertNull(f.state.outcome)
        f.emit(2)
        assertEquals(1, f.state.totalRepetitions)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.resume().disposition)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.continueWorkout().disposition)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.requestDiscard().disposition)
    }

    @Test
    fun `retry after confirmed failure keeps candidate and issues a new request`() {
        val f = SessionTestFixture()
        f.start()
        val first = f.save()
        val candidate = f.state.saveCandidate
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.clock.advance(1_000)
        f.controller.retrySave()
        val retry = checkNotNull(f.state.saveAttempt)
        assertSame(candidate, f.state.saveCandidate)
        assertEquals(first.candidateId, retry.candidateId)
        assertNotEquals(first.requestId, retry.requestId)
        assertEquals(WorkoutSaveStatus.IN_FLIGHT, retry.status)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, f.state.progress)
        assertEquals(
            WorkoutEventDisposition.IGNORED,
            f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED, first).disposition
        )
        assertEquals(retry, f.state.saveAttempt)
        f.resolve(WorkoutSaveStatus.SAVED)
        assertEquals(candidate?.endedAt, f.state.endedAt)
        assertEquals(candidate?.durationMs, f.state.durationMs)
    }

    @Test
    fun `unknown result blocks resume discard replacement and new request identity`() {
        val f = SessionTestFixture()
        f.start()
        val attempt = f.save()
        val candidate = f.state.saveCandidate
        f.resolve(WorkoutSaveStatus.OUTCOME_UNKNOWN)
        listOf(
            f.controller.returnToWorkout(), f.controller.retrySave(),
            f.controller.requestExit(), f.controller.requestDiscard(),
            f.controller.confirmDiscard(), f.controller.continueWorkout(),
            f.controller.saveAndExit(), f.controller.resume(), f.controller.startNextSet()
        ).forEach { assertEquals(WorkoutEventDisposition.REJECTED, it.disposition) }
        assertSame(candidate, f.state.saveCandidate)
        assertEquals(attempt.requestId, f.state.saveAttempt?.requestId)
        f.controller.retryUnknownSave()
        assertEquals(attempt.requestId, f.state.saveAttempt?.requestId)
        assertEquals(attempt.candidateId, f.state.saveAttempt?.candidateId)
        assertEquals(WorkoutSaveStatus.IN_FLIGHT, f.state.saveAttempt?.status)
        assertNull(f.state.outcome)
    }

    @Test
    fun `in flight result cannot be treated as failure by user actions`() {
        val f = SessionTestFixture()
        f.start()
        f.save()
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.returnToWorkout().disposition)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.retrySave().disposition)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.retryUnknownSave().disposition)
        assertEquals(WorkoutSaveStatus.IN_FLIGHT, f.state.saveAttempt?.status)
        f.resolve(WorkoutSaveStatus.OUTCOME_UNKNOWN)
        f.resolve(WorkoutSaveStatus.IN_FLIGHT)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, f.state.progress)
    }

    @Test
    fun `unknown request may resolve to success or confirmed failure`() {
        listOf(WorkoutSaveStatus.SAVED, WorkoutSaveStatus.NOT_SAVED_CONFIRMED).forEach { final ->
            val f = SessionTestFixture()
            f.start()
            f.save()
            f.resolve(WorkoutSaveStatus.OUTCOME_UNKNOWN)
            f.resolve(final)
            assertEquals(final, f.state.saveAttempt?.status)
            assertEquals(
                if (final == WorkoutSaveStatus.SAVED) WorkoutSessionProgress.FINISHED
                else WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE,
                f.state.progress
            )
        }
    }

    @Test
    fun `failed measuring workout returns only on user choice through a new TOP baseline`() {
        val f = SessionTestFixture(repetitions = 10, sets = 3)
        f.start()
        f.emit(10, seq = 11)
        f.controller.startNextSet()
        f.emit(10)
        f.emit(16, seq = 18)
        assertEquals(16, f.state.totalRepetitions)
        val oldSegment = checkNotNull(f.state.measurementSegmentId)
        val first = f.save()
        val candidate = checkNotNull(f.state.saveCandidate)
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        assertEquals(listOf(10), f.state.completedSetRepetitions)
        assertEquals(6, f.state.currentSetRepetitions)
        assertEquals(16, f.state.totalRepetitions)
        assertEquals(2, f.state.currentSetNumber)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(WorkoutPreparationReason.SAVE_RETURN, f.state.preparationReason)
        assertNotEquals(oldSegment, f.state.measurementSegmentId)
        assertNull(f.state.saveCandidate)
        assertNull(f.state.saveAttempt)
        assertEquals(WorkoutRejection.STALE_SEGMENT, f.emit(17, segment = oldSegment).rejection)
        f.emit(17)
        assertEquals(16, f.state.totalRepetitions)
        f.emit(18)
        assertEquals(17, f.state.totalRepetitions)
        assertEquals(16, candidate.totalRepetitions)
        assertEquals(listOf(10), candidate.completedSetRepetitions)
        val second = f.save()
        assertNotEquals(first.candidateId, second.candidateId)
        assertNotEquals(first.requestId, second.requestId)
        assertEquals(17, f.state.saveCandidate?.totalRepetitions)
    }

    @Test
    fun `paused workout returns paused and rest returns rest without automatic measurement`() {
        val paused = SessionTestFixture()
        paused.start()
        paused.emit(1)
        paused.controller.pause()
        paused.save()
        paused.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        paused.controller.returnToWorkout()
        assertEquals(WorkoutSessionProgress.PAUSED, paused.state.progress)
        assertNull(paused.state.measurementSegmentId)
        assertEquals(1, paused.state.totalRepetitions)
        paused.controller.resume()
        assertEquals(WorkoutSessionProgress.PREPARING, paused.state.progress)

        val rest = SessionTestFixture(repetitions = 1)
        rest.start()
        rest.emit(1)
        rest.save()
        rest.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        rest.controller.returnToWorkout()
        assertEquals(WorkoutSessionProgress.RESTING, rest.state.progress)
        assertEquals(listOf(1), rest.state.completedSetRepetitions)
        assertEquals(1, rest.state.currentSetNumber)
        assertNull(rest.state.measurementSegmentId)
        rest.emit(2)
        assertEquals(1, rest.state.totalRepetitions)
        rest.controller.startNextSet()
        assertEquals(WorkoutSessionProgress.PREPARING, rest.state.progress)
        assertEquals(2, rest.state.currentSetNumber)
    }

    @Test
    fun `preparing workout keeps original preparation reason on failed save return`() {
        val f = SessionTestFixture(repetitions = 1, sets = 3)
        f.controller.start()
        assertPreparationRestored(f, WorkoutPreparationReason.INITIAL)
        f.emit(0)
        f.controller.pause()
        f.controller.resume()
        assertPreparationRestored(f, WorkoutPreparationReason.RESUME)
        f.emit(0)
        f.emit(1)
        f.controller.startNextSet()
        assertPreparationRestored(f, WorkoutPreparationReason.NEXT_SET)
    }

    @Test
    fun `foreign candidate or request result cannot terminate a pending save`() {
        val f = SessionTestFixture()
        f.start()
        val attempt = f.save()
        assertEquals(
            WorkoutEventDisposition.IGNORED,
            f.controller.onSaveResult("foreign", attempt.requestId, WorkoutSaveStatus.SAVED).disposition
        )
        assertEquals(
            WorkoutEventDisposition.IGNORED,
            f.controller.onSaveResult(attempt.candidateId, "foreign", WorkoutSaveStatus.SAVED).disposition
        )
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, f.state.progress)
        assertNull(f.state.outcome)
    }

    @Test
    fun `obsolete failure and unknown results do not affect a new candidate`() {
        val f = SessionTestFixture()
        f.start()
        val old = f.save()
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        f.emit(0)
        f.emit(1)
        val current = f.save()
        listOf(
            WorkoutSaveStatus.NOT_SAVED_CONFIRMED,
            WorkoutSaveStatus.OUTCOME_UNKNOWN,
            WorkoutSaveStatus.IN_FLIGHT
        ).forEach { result ->
            assertEquals(WorkoutEventDisposition.IGNORED, f.resolve(result, old).disposition)
        }
        assertEquals(current, f.state.saveAttempt)
        assertEquals(1, f.state.totalRepetitions)
    }

    @Test
    fun `contradictory success for failed request blocks resumed exercise`() {
        val f = SessionTestFixture()
        f.start()
        f.emit(1)
        val failed = f.save()
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        f.emit(1)
        assertEquals(
            WorkoutRejection.SAVE_RESULT_CONFLICT,
            f.resolve(WorkoutSaveStatus.SAVED, failed).rejection
        )
        assertEquals(WorkoutSessionProgress.CONTRACT_VIOLATION, f.state.progress)
        assertNotNull(f.state.saveConflict)
        assertEquals(failed.requestId, f.state.saveConflict?.requestId)
        assertNull(f.state.measurementSegmentId)
        f.emit(2)
        assertEquals(1, f.state.totalRepetitions)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.resume().disposition)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.requestExit().disposition)
    }

    @Test
    fun `old failed request succeeding during retry also blocks the new attempt`() {
        val f = SessionTestFixture()
        f.start()
        val failed = f.save()
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.retrySave()
        f.resolve(WorkoutSaveStatus.SAVED, failed)
        assertEquals(WorkoutSessionProgress.CONTRACT_VIOLATION, f.state.progress)
        assertEquals(WorkoutRejection.SAVE_RESULT_CONFLICT, f.resolve(WorkoutSaveStatus.SAVED).rejection)
        assertNull(f.state.outcome)
    }

    @Test
    fun `contradiction after success preserves final result and signals a conflict`() {
        val f = SessionTestFixture()
        f.start()
        val attempt = f.save()
        f.resolve(WorkoutSaveStatus.SAVED)
        val final = f.state.outcome
        f.clock.advance(1_000)
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED, attempt)
        assertEquals(WorkoutSessionProgress.CONTRACT_VIOLATION, f.state.progress)
        assertSame(final, f.state.outcome)
        assertEquals(final?.durationMs, f.state.durationMs)
        assertEquals(final?.endedAt, f.state.endedAt)
    }

    @Test
    fun `candidate completed sets cannot be mutated or change after later exercise`() {
        val f = SessionTestFixture(repetitions = 1, sets = 3)
        f.start()
        f.emit(1)
        f.save()
        val candidate = checkNotNull(f.state.saveCandidate)
        assertThrows(UnsupportedOperationException::class.java) {
            (candidate.completedSetRepetitions as MutableList<Int>).add(99)
        }
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        f.controller.startNextSet()
        f.emit(1)
        f.emit(2)
        assertEquals(listOf(1), candidate.completedSetRepetitions)
        assertEquals(1, candidate.totalRepetitions)
        assertEquals(listOf(1, 1), f.state.completedSetRepetitions)
    }

    @Test
    fun `confirmed failure duplicates do not leave choice state`() {
        val f = SessionTestFixture()
        f.start()
        f.save()
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        val before = f.state
        assertEquals(
            WorkoutEventDisposition.IGNORED,
            f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED).disposition
        )
        f.resolve(WorkoutSaveStatus.OUTCOME_UNKNOWN)
        assertEquals(before, f.state)
    }

    @Test
    fun `failed save return can complete remaining sets without double counting`() {
        val f = SessionTestFixture(repetitions = 2, sets = 2)
        f.start()
        f.emit(1)
        val failed = f.save()
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        f.emit(2)
        assertEquals(1, f.state.totalRepetitions)
        assertEquals(1, f.emit(3).completedSetNumber)
        f.controller.startNextSet()
        f.emit(3)
        f.emit(4)
        val final = f.emit(5).outcome
        assertEquals(WorkoutEndReason.GOAL_COMPLETED, final?.reason)
        assertEquals(listOf(2, 2), final?.completedSetRepetitions)
        assertEquals(4, final?.totalRepetitions)
        assertEquals(WorkoutEventDisposition.IGNORED,
            f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED, failed).disposition)
        f.resolve(WorkoutSaveStatus.SAVED, failed)
        assertEquals(WorkoutSessionProgress.CONTRACT_VIOLATION, f.state.progress)
        assertSame(final, f.state.outcome)
        assertEquals(4, f.state.totalRepetitions)
    }

    @Test
    fun `late success for invalidated failure after discard preserves final snapshot`() {
        val f = SessionTestFixture()
        f.start()
        val failed = f.save()
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        f.controller.requestExit()
        f.controller.requestDiscard()
        f.controller.confirmDiscard()
        val final = f.state.outcome
        f.resolve(WorkoutSaveStatus.SAVED, failed)
        assertEquals(WorkoutSessionProgress.CONTRACT_VIOLATION, f.state.progress)
        assertSame(final, f.state.outcome)
        assertNull(f.state.outcome?.toSummary())
    }

    private fun assertPreparationRestored(f: SessionTestFixture, reason: WorkoutPreparationReason) {
        val segment = f.state.measurementSegmentId
        f.save()
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(reason, f.state.preparationReason)
        assertNotEquals(segment, f.state.measurementSegmentId)
    }
}
