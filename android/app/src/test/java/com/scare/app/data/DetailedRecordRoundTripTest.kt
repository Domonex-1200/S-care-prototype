package com.scare.app.data

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.scare.app.analysis.common.*
import com.scare.app.data.mapper.*
import com.scare.app.data.remote.*
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.presentation.records.toRecordsUi
import com.scare.app.session.*
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DetailedRecordRoundTripTest {
    private val start = Instant.parse("2026-11-16T01:00:00Z")
    private val api = ExerciseRecordApi(ApiTransport { _, _, _, _, _ -> error("No network") })

    private fun restore(snapshot: RecordSaveSnapshot): StoredExerciseRecord {
        val json = JsonParser.parseString(GsonBuilder().serializeNulls().create().toJson(snapshot.request)).asJsonObject
        json.addProperty("recordId", 17)
        json.addProperty("createdAt", start.plusSeconds(121).toString())
        return ExerciseRecordMapper.record(api.record(json.toString()))
    }

    @Test fun `all repetition exercises send measured sets and restore angles to record screen`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val angle = when (type) {
                ExerciseType.SQUAT -> PoseAngle.KNEE
                ExerciseType.LUNGE -> PoseAngle.LEFT_KNEE
                else -> PoseAngle.ELBOW
            }
            val measurements = (1..2).flatMap { set -> (1..12).map { rep ->
                RepetitionPoseMeasurement(set, rep, MeasuredSide.LEFT, PoseAngleSample(1, mapOf(angle to 170.0)),
                    PoseAngleSample(2, mapOf(angle to 90.0)), PoseAngleSample(3, mapOf(angle to 170.0)), false)
            } }
            val outcome = WorkoutSessionOutcome(WorkoutEndReason.GOAL_COMPLETED,
                RepetitionWorkoutGoal(type, 12, 2), 2, listOf(12, 12), 0,
                start, start.plusSeconds(120), 120000, poseMeasurements = measurements)
            val snapshot = RecordSaveSnapshot.from(outcome) { "roundtrip-${type.name}" }
            assertNotNull(snapshot.request.poseMeasurements)
            snapshot.request.poseMeasurements!!.addProperty("exerciseType", "PLANK")
            assertEquals(type.name, snapshot.request.poseMeasurements!!.get("exerciseType").asString)
            val ui = restore(snapshot).toRecordsUi(ZoneId.of("Asia/Seoul"))
            assertEquals(2, ui.completedSets)
            assertEquals(2, ui.sets.size)
            assertEquals(12, ui.sets[1].repetitions.size)
            assertEquals(90.0, ui.sets[1].repetitions[11].measurement!!.deepest!!.angles[angle]!!, 0.0)
            assertNull(ui.score)
        }
    }

    @Test fun `partial set and plank hold ranges survive the wire`() {
        val candidate = WorkoutSaveCandidate("partial", RepetitionWorkoutGoal(ExerciseType.SQUAT, 12, 3),
            2, listOf(12), 4, start, start.plusSeconds(60), 60000)
        val partial = restore(RecordSaveSnapshot.from(candidate))
        assertEquals("PARTIAL_RECORD_SAVED", partial.sessionDetails!!.endReason)
        assertEquals("PARTIAL", partial.sessionDetails.sets!![1].status)
        assertEquals(16, partial.repetitionCount)
        val outcome = PlankSessionOutcome(PlankSessionConfig(PlankWorkoutGoal(30000, 2)),
            listOf(30000, 30000), start, start.plusSeconds(80), 80000,
            (1..2).map { HoldSetPoseMeasurement(it, 30000, 50,
                mapOf(PoseAngle.BODY_ALIGNMENT to PoseAngleRange(168.0, 179.0))) })
        val plank = restore(RecordSaveSnapshot.from(outcome) { "plank" }).toRecordsUi(ZoneId.of("UTC"))
        assertEquals(168.0, plank.sets[1].holdMeasurement!!.ranges[PoseAngle.BODY_ALIGNMENT]!!.minDegrees, 0.0)
    }

    @Test fun `corrupt measurements and inconsistent set totals are rejected`() {
        val snapshot = RecordSaveSnapshot.from(WorkoutSaveCandidate("partial",
            RepetitionWorkoutGoal(ExerciseType.SQUAT, 12, 2), 1, emptyList(), 4,
            start, start.plusSeconds(60), 60000))
        val stored = restore(snapshot)
        val bad = ExerciseRecordResponse(17, "SQUAT", start.toString(), start.plusSeconds(60).toString(),
            60000, 5, null, null, emptyList(), start.toString(), stored.sessionDetails)
        assertThrows(IllegalArgumentException::class.java) { ExerciseRecordMapper.record(bad) }
    }
}
