package com.scare.app.session

import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.squat.SquatPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkoutSessionControllerTest {
    @Test
    fun `session starts preparing and cannot measure before start`() {
        val f = SessionTestFixture()
        assertEquals(ExerciseSessionStatus.IDLE, f.state.sessionStatus)
        assertEquals(WorkoutEventDisposition.IGNORED, f.emit(10).disposition)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.resume().disposition)
        assertNull(f.state.startedAt)
        f.controller.start()
        assertEquals(ExerciseSessionStatus.ACTIVE, f.state.sessionStatus)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(WorkoutPreparationReason.INITIAL, f.state.preparationReason)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.start().disposition)
        assertEquals(0, f.state.totalRepetitions)
    }

    @Test
    fun `all repetition exercises finish the last set exactly once`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val f = SessionTestFixture(repetitions = 2, sets = 1, type = type)
            f.start()
            assertNull(f.emit(1).completedSetNumber)
            val complete = f.emit(2)
            assertEquals(1, complete.completedSetNumber)
            assertEquals(WorkoutEndReason.GOAL_COMPLETED, complete.outcome?.reason)
            assertEquals(ExerciseSessionStatus.COMPLETED, f.state.sessionStatus)
            assertEquals(listOf(2), f.state.completedSetRepetitions)
            assertEquals(0, f.state.currentSetRepetitions)
            assertEquals(2, f.state.totalRepetitions)
            assertNull(f.emit(3).completedSetNumber)
            assertNull(f.controller.confirmDiscard().outcome)
            assertEquals(2, f.state.totalRepetitions)
            assertEquals(2, complete.outcome?.toSummary()?.repetitionCount)
            assertNull(complete.outcome?.toSummary()?.holdDurationMs)
            assertNull(complete.outcome?.toSummary()?.score)
        }
    }

    @Test
    fun `set completion moves repetitions without double counting and emits once`() {
        val f = SessionTestFixture(repetitions = 2)
        f.start()
        f.emit(1)
        assertEquals(1, f.emit(2).completedSetNumber)
        assertEquals(2, f.state.totalRepetitions)
        assertEquals(listOf(2), f.state.completedSetRepetitions)
        assertEquals(0, f.state.currentSetRepetitions)
        assertEquals(1, f.state.currentSetNumber)
        assertEquals(WorkoutSessionProgress.RESTING, f.state.progress)
        repeat(5) { assertNull(f.emit(2).completedSetNumber) }
        assertEquals(listOf(2), f.state.completedSetRepetitions)
    }

    @Test
    fun `missing results can reach target but excess is not carried to next set`() {
        val f = SessionTestFixture(repetitions = 2)
        f.start()
        assertEquals(1, f.emit(5, seq = 6).completedSetNumber)
        assertEquals(2, f.state.totalRepetitions)
        f.emit(9)
        f.clock.advance(1_000_000)
        assertEquals(WorkoutSessionProgress.RESTING, f.state.progress)
        f.controller.startNextSet()
        assertEquals(2, f.state.currentSetNumber)
        assertEquals(0, f.state.currentSetRepetitions)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.startNextSet().disposition)
        f.emit(10)
        assertEquals(2, f.state.totalRepetitions)
        f.emit(11)
        assertEquals(1, f.state.currentSetRepetitions)
        assertEquals(3, f.state.totalRepetitions)
    }

    @Test
    fun `pause preserves counts and resume absorbs the old partial repetition`() {
        val f = SessionTestFixture()
        f.start()
        f.emit(1)
        val oldSegment = checkNotNull(f.state.measurementSegmentId)
        f.controller.pause()
        f.emit(2, segment = oldSegment)
        assertEquals(1, f.state.totalRepetitions)
        f.controller.resume()
        assertNotEquals(oldSegment, f.state.measurementSegmentId)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(WorkoutRejection.STALE_SEGMENT, f.emit(2, segment = oldSegment).rejection)
        f.emit(2, hasEvidence = false)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        f.emit(2)
        assertEquals(1, f.state.currentSetRepetitions)
        f.emit(3)
        assertEquals(2, f.state.currentSetRepetitions)
    }

    @Test
    fun `tracking and TOP phase alone do not certify actual TOP including lunge`() {
        val f = SessionTestFixture(type = ExerciseType.LUNGE)
        f.controller.start()
        f.emit(0, hasEvidence = false, phase = LungePhase.TOP)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        f.emit(0, tracking = PoseTrackingStatus.LOW_CONFIDENCE)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        f.emit(0, phase = LungePhase.BOTTOM)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        f.emit(0)
        assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
    }

    @Test
    fun `TOP evidence must match the same segment sequence timestamp and exercise`() {
        val mutations: List<(WorkoutTopEvidence) -> WorkoutTopEvidence?> = listOf(
            { it.copy(measurementSegmentId = it.measurementSegmentId + 1) },
            { it.copy(sequenceNumber = it.sequenceNumber + 1) },
            { it.copy(timestampMs = it.timestampMs + 1) },
            { it.copy(exerciseType = ExerciseType.LUNGE) },
            { null }
        )
        mutations.forEach { mutate ->
            val f = SessionTestFixture()
            f.controller.start()
            val correct = WorkoutTopEvidence(
                checkNotNull(f.state.measurementSegmentId), 1, 10, ExerciseType.SQUAT
            )
            f.emit(0, seq = 1, timestamp = 10, evidence = mutate(correct))
            assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
            f.emit(0)
            assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
        }
    }

    @Test
    fun `duplicate reverse and timestamp regressing results cannot alter baseline`() {
        val f = SessionTestFixture(repetitions = 10)
        f.start()
        f.emit(1, seq = 2)
        assertEquals(WorkoutRejection.INVALID_ORDER, f.emit(2, seq = 2).rejection)
        assertEquals(WorkoutRejection.INVALID_ORDER, f.emit(2, seq = 1).rejection)
        assertEquals(WorkoutRejection.INVALID_ORDER, f.emit(2, seq = 3, timestamp = 20).rejection)
        f.emit(2, seq = 3, timestamp = 30)
        f.emit(2)
        assertEquals(2, f.state.totalRepetitions)
    }

    @Test
    fun `counter decrease or impossible jump requires a new baseline`() {
        listOf(0, 4).forEach { invalid ->
            val f = SessionTestFixture(repetitions = 10)
            f.start()
            f.emit(1)
            val segment = f.state.measurementSegmentId
            assertEquals(WorkoutRejection.COUNTER_DISCONTINUITY, f.emit(invalid).rejection)
            assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
            assertEquals(WorkoutPreparationReason.ANALYSIS_RECOVERY, f.state.preparationReason)
            assertNotEquals(segment, f.state.measurementSegmentId)
            assertEquals(1, f.state.totalRepetitions)
            f.emit(20)
            assertEquals(1, f.state.totalRepetitions)
            f.emit(21)
            assertEquals(2, f.state.totalRepetitions)
        }
    }

    @Test
    fun `negative null and wrong exercise inputs are rejected without changing counts`() {
        val f = SessionTestFixture()
        f.start()
        assertEquals(WorkoutRejection.INVALID_ANALYSIS, f.emit(null).rejection)
        assertEquals(WorkoutRejection.INVALID_ANALYSIS, f.emit(-1).rejection)
        assertEquals(
            WorkoutRejection.INVALID_ANALYSIS,
            f.emit(1, exerciseType = ExerciseType.LUNGE).rejection
        )
        assertEquals(WorkoutRejection.INVALID_ANALYSIS, f.emit(1, seq = -1).rejection)
        assertEquals(WorkoutRejection.INVALID_ANALYSIS, f.emit(1, timestamp = -1).rejection)
        assertEquals(0, f.state.totalRepetitions)
        assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
    }

    @Test
    fun `tracking failure preserves counts but cannot introduce a repetition`() {
        val f = SessionTestFixture()
        f.start()
        f.emit(0, tracking = PoseTrackingStatus.NO_POSE, phase = null)
        assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
        assertEquals(
            WorkoutRejection.INVALID_ANALYSIS,
            f.emit(1, tracking = PoseTrackingStatus.NO_POSE, phase = null).rejection
        )
        assertEquals(0, f.state.totalRepetitions)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
    }

    @Test
    fun `missing delivery admits only a verifiable count delta within the same segment`() {
        val f = SessionTestFixture(repetitions = 10)
        f.start()
        f.emit(1, seq = 2)
        f.emit(4, seq = 5)
        assertEquals(4, f.state.totalRepetitions)
        f.controller.pause()
        f.controller.resume()
        f.emit(100, seq = 100)
        assertEquals(4, f.state.totalRepetitions)
        f.emit(101)
        assertEquals(5, f.state.totalRepetitions)
    }

    @Test
    fun `tracking failure may carry counts from missing successful analysis results`() {
        val f = SessionTestFixture(repetitions = 10)
        f.start()
        f.emit(2, seq = 4, tracking = PoseTrackingStatus.NO_POSE, phase = null)
        assertEquals(2, f.state.totalRepetitions)
        assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
        f.emit(2, tracking = PoseTrackingStatus.LOW_CONFIDENCE, phase = null)
        assertEquals(2, f.state.totalRepetitions)
        f.emit(3)
        assertEquals(3, f.state.totalRepetitions)
    }

    @Test
    fun `exit cancellation preserves paused rest and original preparation states`() {
        val f = SessionTestFixture(repetitions = 1)
        f.controller.start()
        val firstSegment = f.state.measurementSegmentId
        f.controller.requestExit()
        f.controller.continueWorkout()
        assertEquals(WorkoutPreparationReason.INITIAL, f.state.preparationReason)
        assertNotEquals(firstSegment, f.state.measurementSegmentId)
        f.emit(0)
        f.controller.pause()
        f.controller.requestExit()
        f.controller.continueWorkout()
        assertEquals(WorkoutSessionProgress.PAUSED, f.state.progress)
        f.controller.resume()
        f.emit(0)
        f.emit(1)
        f.controller.requestExit()
        f.controller.continueWorkout()
        assertEquals(WorkoutSessionProgress.RESTING, f.state.progress)
        assertEquals(listOf(1), f.state.completedSetRepetitions)
    }

    @Test
    fun `continuing after exit confirmation returns measuring through preparation`() {
        val f = SessionTestFixture()
        f.start()
        f.emit(1)
        f.controller.requestExit()
        f.emit(2)
        f.controller.continueWorkout()
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertEquals(1, f.state.totalRepetitions)
        f.emit(2)
        f.emit(3)
        assertEquals(2, f.state.totalRepetitions)
    }

    @Test
    fun `discard requires confirmation and cannot create a save request`() {
        val f = SessionTestFixture()
        f.start()
        f.emit(1)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.confirmDiscard().disposition)
        f.controller.requestExit()
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.confirmDiscard().disposition)
        f.controller.requestDiscard()
        f.controller.cancelDiscard()
        assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, f.state.progress)
        f.controller.requestDiscard()
        val result = f.controller.confirmDiscard()
        assertEquals(WorkoutEndReason.RECORD_DISCARDED, result.outcome?.reason)
        assertEquals(ExerciseSessionStatus.CANCELLED, f.state.sessionStatus)
        assertEquals(1, result.outcome?.totalRepetitions)
        assertNull(result.outcome?.toSummary())
        assertNull(f.state.saveAttempt)
        assertNull(f.state.saveCandidate)
        assertNull(f.controller.confirmDiscard().outcome)
    }

    @Test
    fun `previous state snapshots and lists remain immutable`() {
        val f = SessionTestFixture(repetitions = 1)
        f.start()
        val before = f.state
        f.emit(1)
        val resting = f.state
        f.controller.startNextSet()
        f.emit(1)
        f.emit(2)
        assertEquals(emptyList<Int>(), before.completedSetRepetitions)
        assertEquals(listOf(1), resting.completedSetRepetitions)
        assertEquals(listOf(1, 1), f.state.completedSetRepetitions)
        assertThrows(UnsupportedOperationException::class.java) {
            (resting.completedSetRepetitions as MutableList<Int>).add(99)
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (checkNotNull(f.state.outcome).completedSetRepetitions as MutableList<Int>).clear()
        }
    }

    @Test
    fun `invalid event order leaves workout unchanged`() {
        val f = SessionTestFixture()
        f.start()
        val before = f.state
        listOf(
            f.controller.startNextSet(), f.controller.resume(), f.controller.saveAndExit(),
            f.controller.retrySave(), f.controller.retryUnknownSave(),
            f.controller.returnToWorkout(), f.controller.continueWorkout(),
            f.controller.requestDiscard(), f.controller.cancelDiscard()
        ).forEach { assertEquals(WorkoutEventDisposition.REJECTED, it.disposition) }
        assertEquals(before, f.state)
    }
}
