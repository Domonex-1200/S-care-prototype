package com.scare.app.ui.records

import com.scare.app.analysis.common.ExerciseType
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class RecordsUiModelsTest {
    @Test fun `snapshots copy collections and expose unmodifiable views`() {
        val date = LocalDate.of(2026, 10, 31)
        val sets = mutableListOf(RecordSetUiModel(1, RecordPerformance.Repetitions(10, 10)))
        val record = WorkoutRecordUiModel("id", ExerciseType.SQUAT, date, "", "", RecordPerformance.Repetitions(10), 1, 1000, sets)
        val records = mutableListOf(record); val dates = mutableSetOf(date)
        val state = RecordsCalendarUiState(YearMonth.from(date), date, dates, RecordsMonthlySummary(1, 1, 1), records)
        records.clear(); dates.clear(); sets.clear()
        assertEquals(1, state.selectedRecords.size); assertEquals(setOf(date), state.workoutDates); assertEquals(1, record.sets.size)
        try { (state.selectedRecords as MutableList<*>).clear(); fail("must reject mutation") } catch (_: UnsupportedOperationException) { }
        try { (state.workoutDates as MutableSet<*>).clear(); fail("must reject mutation") } catch (_: UnsupportedOperationException) { }
    }
    @Test fun `set details preserve only supplied repetitions in an unmodifiable list`() {
        val repetitions = mutableListOf(RecordRepetitionUiModel(4, "상체 기울기"))
        val set = RecordSetUiModel(2, RecordPerformance.Repetitions(10), repetitions = repetitions)
        repetitions.clear()

        assertEquals(listOf(4), set.repetitions.map { it.number })
        assertThrows(UnsupportedOperationException::class.java) {
            (set.repetitions as MutableList<RecordRepetitionUiModel>).clear()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `set detail cannot refer to a repetition outside the accepted count`() {
        RecordSetUiModel(1, RecordPerformance.Repetitions(2),
            repetitions = listOf(RecordRepetitionUiModel(3)))
    }

    @Test fun `normal ratio is count ratio and absent for no observations`() {
        assertEquals(0.82f, RecordMovementUiState(82, 18).normalRatio!!, 0.0001f)
        assertNull(RecordMovementUiState(0, 0).normalRatio)
    }
    @Test(expected = IllegalArgumentException::class) fun `plank cannot use repetition performance`() {
        WorkoutRecordUiModel("id", ExerciseType.PLANK, LocalDate.of(2026, 10, 31), "", "",
            RecordPerformance.Repetitions(30), 1, 1000)
    }
    @Test(expected = IllegalArgumentException::class) fun `non finite weekly ratios are rejected`() {
        WeeklyRatioUiModel(LocalDate.of(2026, 10, 26), Float.NaN)
    }
}