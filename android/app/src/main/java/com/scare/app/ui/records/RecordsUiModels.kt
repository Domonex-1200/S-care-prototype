package com.scare.app.ui.records

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.session.RepetitionPoseMeasurement
import com.scare.app.session.HoldSetPoseMeasurement
import java.time.LocalDate
import java.time.YearMonth
import java.util.Collections

/** Presentation snapshots only: not API DTOs, persisted records, or live session results. */
sealed interface RecordPerformance {
    data class Repetitions(val count: Int, val target: Int? = null) : RecordPerformance
    data class HoldMilliseconds(val milliseconds: Long) : RecordPerformance
    data class HoldSeconds(val seconds: Long, val targetSeconds: Long? = null) : RecordPerformance
}

class RecordSetUiModel(
    val number: Int,
    val performance: RecordPerformance,
    val normalCount: Int? = null,
    val abnormalCount: Int? = null,
    val score: Int? = null,
    repetitions: List<RecordRepetitionUiModel> = emptyList(),
    val holdMeasurement: HoldSetPoseMeasurement? = null
) {
    val repetitions: List<RecordRepetitionUiModel> = Collections.unmodifiableList(repetitions.toList())

    init {
        require(number > 0)
        require(this.repetitions.map { it.number }.distinct().size == this.repetitions.size)
        val count = (performance as? RecordPerformance.Repetitions)?.count
        require(this.repetitions.all { rep ->
            count != null && rep.number in 1..count && rep.measurement?.let {
                it.setNumber == number && it.repetitionNumber == rep.number
            } != false
        })
    }
}

data class RecordRepetitionUiModel(
    val number: Int,
    val issue: String? = null,
    val measurement: RepetitionPoseMeasurement? = null
)

data class RecordCoachingUiModel(
    val strengths: String? = null,
    val improvements: String? = null,
    val setTrends: String? = null,
    val nextExercise: String? = null,
    val aiSummary: String? = null
)

data class RecordMovementUiState(val normalCount: Int, val abnormalCount: Int) {
    init { require(normalCount >= 0 && abnormalCount >= 0) }
    val normalRatio: Float? get() = (normalCount.toLong() + abnormalCount).takeIf { it > 0 }
        ?.let { normalCount.toFloat() / it }
}

class WorkoutRecordUiModel(val id: String, val exerciseType: ExerciseType, val date: LocalDate,
    val timeLabel: String, val statusLabel: String?, val performance: RecordPerformance,
    val completedSets: Int?, val durationMs: Long, sets: List<RecordSetUiModel> = emptyList(),
    val movements: RecordMovementUiState? = null, val commonError: String? = null, val feedback: String? = null,
    val score: Int? = null, feedbackCodes: List<String>? = null,
    val coaching: RecordCoachingUiModel? = null,
    val poseTrend: com.scare.app.data.remote.PoseTrend? = null,
    val goal: com.scare.app.data.remote.RecordGoalDto? = null,
    val timing: com.scare.app.session.WorkoutPhaseTiming? = null) {
    val isDemo = feedbackCodes?.contains("SCARE_DEMO_2026_AUTUMN") == true
    val feedbackCodes: List<String>? = feedbackCodes?.let { codes ->
        Collections.unmodifiableList(codes.filterNot { it == "SCARE_DEMO_2026_AUTUMN" })
    }
    val sets: List<RecordSetUiModel> = Collections.unmodifiableList(sets.toList())
    init {
        require(if (exerciseType == ExerciseType.PLANK) (performance is RecordPerformance.HoldSeconds || performance is RecordPerformance.HoldMilliseconds)
            else performance is RecordPerformance.Repetitions)
        require(sets.all { if (exerciseType == ExerciseType.PLANK) (it.performance is RecordPerformance.HoldSeconds || it.performance is RecordPerformance.HoldMilliseconds)
            else it.performance is RecordPerformance.Repetitions })
    }
}

data class RecordsMonthlySummary(val workouts: Int, val completedSets: Int?, val exerciseKinds: Int)

class RecordsCalendarUiState(val month: YearMonth, val selectedDate: LocalDate,
    workoutDates: Set<LocalDate>, val summary: RecordsMonthlySummary,
    selectedRecords: List<WorkoutRecordUiModel>) {
    val workoutDates: Set<LocalDate> = Collections.unmodifiableSet(workoutDates.toSet())
    val selectedRecords: List<WorkoutRecordUiModel> = Collections.unmodifiableList(selectedRecords.toList())
    init { require(YearMonth.from(selectedDate) == month); require(selectedRecords.all { it.date == selectedDate }) }
}

data class WeeklyRatioUiModel(val date: LocalDate, val normalRatio: Float?) {
    init { require(normalRatio == null || normalRatio.isFinite() && normalRatio in 0f..1f) }
}

class WeeklyAnalysisUiState(val weekStart: LocalDate, val selectedExercise: ExerciseType?,
    val workouts: Int, val completedSets: Int, val totalRepetitions: Int,
    dailyRatios: List<WeeklyRatioUiModel>, val movements: RecordMovementUiState?, val coaching: String?) {
    val dailyRatios: List<WeeklyRatioUiModel> = Collections.unmodifiableList(dailyRatios.toList())
    init { require(dailyRatios.size == 7); require(dailyRatios.map { it.date } == (0L..6L).map(weekStart::plusDays)) }
}
