package com.scare.app.presentation.exercise.session

import com.google.gson.JsonParser
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.mapper.PoseMeasurementExport
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.session.RepetitionPoseMeasurement
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.session.WorkoutEndReason
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutSessionRuntimeTest {
    @Test
    fun `actual analyzers connect to session counts for all repetition exercises`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val f = WorkoutRuntimeFixture(repetitions = 1, sets = 1, type = type)
            f.start()
            assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
            f.repetition()
            assertEquals(1, f.state.totalRepetitions)
            assertEquals(WorkoutEndReason.GOAL_COMPLETED, f.state.outcome?.reason)
            f.repetition()
            assertEquals(1, f.state.totalRepetitions)
        }
    }

    @Test
    fun `handoff JSON preserves session set repetition and measured angles`() {
        for ((type, angle) in listOf(
            ExerciseType.SQUAT to PoseAngle.KNEE,
            ExerciseType.LUNGE to PoseAngle.LEFT_KNEE,
            ExerciseType.PUSH_UP to PoseAngle.ELBOW
        )) {
            val f = WorkoutRuntimeFixture(repetitions = 1, sets = 1, type = type)
            f.start()
            f.repetition()

            val snapshot = RecordSaveSnapshot.from(checkNotNull(f.state.outcome))
            val json = JsonParser.parseString(checkNotNull(snapshot.poseMeasurementsJson)).asJsonObject
            val set = json.getAsJsonArray("sets").single().asJsonObject
            val rep = set.getAsJsonArray("repetitions").single().asJsonObject
            assertEquals(type.name, json.get("exerciseType").asString)
            assertEquals("REPETITIONS", json.get("measurementType").asString)
            assertEquals(1, set.get("setNumber").asInt)
            assertEquals(1, rep.get("repetitionNumber").asInt)
            assertEquals(90.0, rep.getAsJsonObject("lowest").get(angle.name).asDouble, 0.01)
            assertNull(snapshot.request.score)
        }
    }

    @Test
    fun `lunge record exports backward tilt as a magnitude without changing the live sample`() {
        val sample = PoseAngleSample(10L, mapOf(PoseAngle.TRUNK_INCLINATION to -12.0))
        val rep = RepetitionPoseMeasurement(1, 1, null, null, sample, null, incomplete = false)
        val json = JsonParser.parseString(checkNotNull(PoseMeasurementExport.repetitions(ExerciseType.LUNGE, listOf(rep))))
        val lowest = json.asJsonObject.getAsJsonArray("sets")[0].asJsonObject.getAsJsonArray("repetitions")[0]
            .asJsonObject.getAsJsonObject("lowest")
        assertEquals(12.0, lowest.get("TRUNK_INCLINATION").asDouble, 0.001)
        assertEquals(-12.0, checkNotNull(sample.angles[PoseAngle.TRUNK_INCLINATION]), 0.001)
    }

    @Test
    fun `handoff JSON retains null when an accepted repetition has no measured angles`() {
        val data = RepetitionPoseMeasurement(2, 3, null, null, null, null, incomplete = true)
        val json = PoseMeasurementExport.repetitions(ExerciseType.SQUAT, listOf(data))
        val set = JsonParser.parseString(checkNotNull(json)).asJsonObject.getAsJsonArray("sets").single().asJsonObject
        val rep = set.getAsJsonArray("repetitions").single().asJsonObject
        assertEquals(2, set.get("setNumber").asInt)
        assertEquals(3, rep.get("repetitionNumber").asInt)
        assertEquals(true, rep.get("incomplete").asBoolean)
        assertEquals(true, rep.get("lowest").isJsonNull)
        assertEquals(true, rep.get("side").isJsonNull)
        assertNull(PoseMeasurementExport.repetitions(ExerciseType.SQUAT, emptyList()))
    }

    @Test
    fun `pose measurement follows real repetitions and resets at the next set`() {
        val f = WorkoutRuntimeFixture(repetitions = 1, sets = 2)
        f.start()
        f.feed(120.0)
        f.feed(90.0)
        f.feed(75.0)
        f.feed(120.0)
        f.feed()
        f.runtime.onUserEvent(WorkoutUserEvent.START_NEXT_SET)
        f.feed()
        f.repetition()
        val measurements = checkNotNull(f.state.outcome).poseMeasurements
        assertEquals(listOf(1 to 1, 2 to 1), measurements.map { it.setNumber to it.repetitionNumber })
        assertEquals(75.0, checkNotNull(measurements[0].deepest?.angles?.get(PoseAngle.KNEE)), 0.01)
        assertEquals(90.0, checkNotNull(measurements[1].deepest?.angles?.get(PoseAngle.KNEE)), 0.01)
        assertNotNull(measurements[0].start)
        assertNotNull(measurements[0].end)
    }

    @Test
    fun `lunge and push up expose the selected movement angles`() {
        for ((type, key) in listOf(ExerciseType.LUNGE to PoseAngle.LEFT_KNEE, ExerciseType.PUSH_UP to PoseAngle.ELBOW)) {
            val f = WorkoutRuntimeFixture(repetitions = 1, sets = 1, type = type)
            f.start()
            f.repetition()
            val rep = checkNotNull(f.state.outcome).poseMeasurements.single()
            assertEquals(90.0, checkNotNull(rep.deepest?.angles?.get(key)), 0.01)
            assertNotNull(rep.side)
        }
    }

    @Test
    fun `partial save freezes only the accepted repetition after pause and recovery`() {
        val f = WorkoutRuntimeFixture()
        f.start()
        f.feed(120.0)
        f.feed(70.0)
        f.runtime.onUserEvent(WorkoutUserEvent.PAUSE)
        f.runtime.onUserEvent(WorkoutUserEvent.RESUME)
        f.feed(120.0)
        f.feed()
        f.repetition()
        f.runtime.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        f.runtime.onUserEvent(WorkoutUserEvent.SAVE_AND_EXIT)
        val candidate = checkNotNull(f.state.saveCandidate)
        val attempt = checkNotNull(f.state.saveAttempt)
        val rep = candidate.poseMeasurements.single()
        assertEquals(90.0, checkNotNull(rep.deepest?.angles?.get(PoseAngle.KNEE)), 0.01)
        f.runtime.acceptSaveResult(candidate.candidateId, attempt.requestId, WorkoutSaveStatus.SAVED)
        assertEquals(candidate.poseMeasurements, f.state.outcome?.poseMeasurements)
        assertEquals(RecordSaveSnapshot.from(candidate).poseMeasurementsJson,
            RecordSaveSnapshot.from(checkNotNull(f.state.outcome)).poseMeasurementsJson)
    }

    @Test
    fun `pause skips analyzer and resumed partial completion is baseline only`() {
        val f = WorkoutRuntimeFixture()
        f.start()
        f.feed(120.0)
        f.feed(90.0)
        val staleFrame = f.frame(120.0)
        val staleToken = f.runtime.captureInput(staleFrame.timestampMs)
        f.runtime.onUserEvent(WorkoutUserEvent.PAUSE)
        assertNull(f.feed())
        assertEquals(0, f.state.totalRepetitions)
        f.runtime.onUserEvent(WorkoutUserEvent.RESUME)
        assertNull(f.runtime.onFrame(staleFrame, staleToken))
        f.feed(120.0)
        val prepared = f.feed()
        assertEquals(1, prepared?.analysis?.repetitionCount)
        assertEquals(0, f.state.totalRepetitions)
        f.repetition()
        assertEquals(1, f.state.totalRepetitions)
    }

    @Test
    fun `all repetition analyzers reenter TOP without counting the old partial movement`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val f = WorkoutRuntimeFixture(type = type)
            f.start()
            f.feed(120.0)
            f.feed(90.0)
            f.runtime.onUserEvent(WorkoutUserEvent.PAUSE)
            f.runtime.onUserEvent(WorkoutUserEvent.RESUME)
            f.feed(120.0)
            val prepared = f.feed()
            assertEquals(1, prepared?.analysis?.repetitionCount)
            assertEquals(0, f.state.totalRepetitions)
            assertEquals(WorkoutSessionProgress.MEASURING, f.state.progress)
            f.repetition()
            assertEquals(1, f.state.totalRepetitions)
        }
    }

    @Test
    fun `rest skips analysis and only manual next set prepares again`() {
        val f = WorkoutRuntimeFixture(repetitions = 1)
        f.start()
        f.repetition()
        assertEquals(WorkoutSessionProgress.RESTING, f.state.progress)
        f.clock.advance(100_000)
        assertNull(f.feed())
        assertEquals(listOf(1), f.state.completedSetRepetitions)
        f.runtime.onUserEvent(WorkoutUserEvent.START_NEXT_SET)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        f.feed()
        f.repetition()
        assertEquals(2, f.state.totalRepetitions)
    }

    @Test
    fun `previous session token is rejected even when segment numbers match`() {
        val first = WorkoutRuntimeFixture()
        first.start()
        val oldFrame = first.frame()
        val oldToken = first.runtime.captureInput(oldFrame.timestampMs)
        val second = WorkoutRuntimeFixture()
        second.start()
        val currentFrame = second.frame()
        val currentToken = second.runtime.captureInput(currentFrame.timestampMs)
        assertEquals(oldToken?.measurementSegmentId, currentToken?.measurementSegmentId)
        assertNotEquals(oldToken?.ownerId, currentToken?.ownerId)
        assertNull(second.runtime.onFrame(oldFrame, oldToken))
        assertNotNull(second.runtime.onFrame(currentFrame, currentToken))
    }

    @Test
    fun `queued pre resume token is rejected before it can mutate analyzer`() {
        val f = WorkoutRuntimeFixture()
        f.start()
        val oldFrame = f.frame(90.0)
        val old = f.runtime.captureInput(oldFrame.timestampMs)
        f.runtime.onUserEvent(WorkoutUserEvent.PAUSE)
        f.runtime.onUserEvent(WorkoutUserEvent.RESUME)
        assertNull(f.runtime.onFrame(oldFrame, old))
        f.feed()
        f.repetition()
        assertEquals(1, f.state.totalRepetitions)
    }

    @Test
    fun `reverse duplicate or mismatched callbacks do not touch analyzer`() {
        val f = WorkoutRuntimeFixture()
        f.start()
        val early = f.frame(90.0)
        val earlyToken = f.runtime.captureInput(early.timestampMs)
        val later = f.frame()
        val laterToken = checkNotNull(f.runtime.captureInput(later.timestampMs))
        assertNull(f.runtime.onFrame(later, laterToken.copy(sequenceNumber = 999)))
        assertNull(f.runtime.onFrame(later.copy(timestampMs = 999), laterToken))
        assertNotNull(f.runtime.onFrame(later, laterToken))
        assertNull(f.runtime.onFrame(later, laterToken))
        assertNull(f.runtime.onFrame(early, earlyToken))
        f.repetition()
        assertEquals(1, f.state.totalRepetitions)
    }

    @Test
    fun `capture rejects duplicate timestamps and bounds pending callbacks`() {
        val f = WorkoutRuntimeFixture()
        f.start()
        val oldFrame = f.frame()
        val old = f.runtime.captureInput(oldFrame.timestampMs)
        assertNull(f.runtime.captureInput(oldFrame.timestampMs))
        assertNull(f.runtime.captureInput(oldFrame.timestampMs - 1))
        repeat(65) { f.runtime.captureInput(f.frame().timestampMs) }
        assertNull(f.runtime.onFrame(oldFrame, old))
        assertNotNull(f.feed())
    }

    @Test
    fun `save wait unknown and failed choice stop analysis until explicit return`() {
        val f = WorkoutRuntimeFixture()
        f.start()
        f.repetition()
        f.runtime.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        assertNull(f.feed())
        f.runtime.onUserEvent(WorkoutUserEvent.SAVE_AND_EXIT)
        val attempt = checkNotNull(f.state.saveAttempt)
        f.runtime.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.OUTCOME_UNKNOWN)
        assertNull(f.feed())
        f.runtime.onUserEvent(WorkoutUserEvent.RETURN_TO_WORKOUT)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, f.state.progress)
        f.runtime.acceptSaveResult(attempt.candidateId, attempt.requestId, WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        assertNull(f.feed())
        f.runtime.onUserEvent(WorkoutUserEvent.RETURN_TO_WORKOUT)
        f.feed()
        f.repetition()
        assertEquals(2, f.state.totalRepetitions)
    }

    @Test
    fun `close rejects late callbacks input and user events`() {
        val f = WorkoutRuntimeFixture()
        f.start()
        val frame = f.frame()
        val token = f.runtime.captureInput(frame.timestampMs)
        f.runtime.close()
        f.runtime.close()
        assertNull(f.runtime.onFrame(frame, token))
        assertNull(f.runtime.captureInput(frame.timestampMs + 1))
        assertNull(f.runtime.onUserEvent(WorkoutUserEvent.RESUME))
    }
}
