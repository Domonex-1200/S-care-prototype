package com.scare.app.ui.records

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.remote.PoseTrend
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class RecordPeriodTest {
    private fun day(date: String) = LocalDate.parse(date)
    private fun record(id: String, date: String, type: ExerciseType = ExerciseType.SQUAT, trend: PoseTrend? = null) =
        WorkoutRecordUiModel(id, type, day(date), "10:00", null,
            if (type == ExerciseType.PLANK) RecordPerformance.HoldMilliseconds(12_000) else RecordPerformance.Repetitions(7),
            1, 30_000, poseTrend = trend)

    @Test fun ongoingMonthComparesEqualElapsedDaysAndLeavesFutureBlank() {
        val rows = listOf(record("1", "2026-11-05"), record("2", "2026-10-05"), record("3", "2026-10-20"),
            record("4", "2026-11-25"))
        val period = recordPeriod(rows, day("2026-11-05"), day("2026-11-10"), false, null)
        assertEquals(day("2026-10-10"), period.previousEnd)
        assertEquals(30_000L, period.currentTotal)
        assertEquals(30_000L, period.previousTotal)
        assertNull(period.buckets.last().current)
    }

    @Test fun overallTimeRepsAndPlankUseIndependentUnits() {
        val date = day("2026-11-05")
        val rows = listOf(record("1", date.toString()), record("2", date.toString(), ExerciseType.PLANK))
        assertEquals(60_000L, recordPeriod(rows, date, date, true, null).currentTotal)
        assertEquals(7L, recordPeriod(rows, date, date, true, ExerciseType.SQUAT).currentTotal)
        assertEquals(12_000L, recordPeriod(rows, date, date, true, ExerciseType.PLANK).currentTotal)
    }

    @Test fun scoreGraphComparesOnlySameExerciseAndRubricAndExcludesUnscoredRows() {
        val rows = listOf(record("1", "2026-11-01", trend = PoseTrend("old", 20)), record("2", "2026-11-04"),
            record("3", "2026-11-05", trend = PoseTrend("pilot-1", 85)),
            record("4", "2026-11-05", ExerciseType.PLANK, PoseTrend("pilot-1", 100)),
            record("5", "2026-10-02", trend = PoseTrend("pilot-1", 73)))
        val period = recordPeriod(rows, day("2026-11-05"), day("2026-11-10"), false, ExerciseType.SQUAT)
        assertEquals(listOf(PosePoint(day("2026-11-05"), 85.0, 1, "3")), period.posture)
        assertEquals(73.0, period.previousPoseAverage!!, 0.001)
    }
}
