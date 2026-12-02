package com.scare.app.ui.records

import com.scare.app.analysis.common.ExerciseType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

internal data class PerformanceBucket(val label: String, val current: Long?, val previous: Long?, val firstRecordDate: LocalDate?)
internal data class PosePoint(val date: LocalDate, val score: Double, val count: Int, val recordId: String)
internal data class RecordPeriod(val start: LocalDate, val end: LocalDate, val previousStart: LocalDate,
    val previousEnd: LocalDate?, val buckets: List<PerformanceBucket>, val currentTotal: Long?, val previousTotal: Long?,
    val rubric: String?, val posture: List<PosePoint>, val previousPosture: List<PosePoint>, val previousPoseAverage: Double?)

internal fun recordPeriod(records: List<WorkoutRecordUiModel>, date: LocalDate, today: LocalDate,
    weekly: Boolean, exercise: ExerciseType?): RecordPeriod {
    val start = if (weekly) date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else date.withDayOfMonth(1)
    val end = if (weekly) start.plusDays(6) else start.plusMonths(1).minusDays(1)
    val prior = if (weekly) start.minusWeeks(1) else start.minusMonths(1)
    val priorEnd = start.minusDays(1)
    val periodSize = ChronoUnit.DAYS.between(start, end).toInt() + 1
    val currentDays = (ChronoUnit.DAYS.between(start, today) + 1).coerceIn(0, periodSize.toLong()).toInt()
    val priorDays = if (today in start..end) currentDays else if (currentDays == 0) 0
        else ChronoUnit.DAYS.between(prior, priorEnd).toInt() + 1
    val earlierEnd = if (priorDays == 0) null else minOf(prior.plusDays(priorDays - 1L), priorEnd)
    val matching = records.filter { exercise == null || it.exerciseType == exercise }.groupBy { it.date }
    fun value(row: WorkoutRecordUiModel): Long = when {
        exercise == null -> row.durationMs
        row.performance is RecordPerformance.Repetitions -> row.performance.count.toLong()
        row.performance is RecordPerformance.HoldMilliseconds -> row.performance.milliseconds
        row.performance is RecordPerformance.HoldSeconds -> row.performance.seconds * 1000
        else -> 0L
    }
    fun dates(from: LocalDate, size: Int) = (0 until size).map { from.plusDays(it.toLong()) }
    fun points(from: LocalDate, through: LocalDate?) = if (through == null) emptyList() else
        dates(from, ChronoUnit.DAYS.between(from, through).toInt() + 1).flatMap { matching[it].orEmpty() }
    val latest = start.plusDays(currentDays - 1L).takeIf { currentDays > 0 }
    val currentRecords = points(start, latest)
    val previousRecords = points(prior, earlierEnd)
    val width = if (weekly) 1 else 7
    val bucketEnd = maxOf(periodSize, priorDays)
    val buckets = (0 until bucketEnd step width).map { offset ->
        val currentDates = dates(start, currentDays).drop(offset).take(width)
        val previousDates = dates(prior, priorDays).drop(offset).take(width).filter { it <= priorEnd }
        val label = if (weekly) (offset + 1).let { listOf("월", "화", "수", "목", "금", "토", "일")[it - 1] }
            else "${offset + 1}~${minOf(offset + width, bucketEnd)}일"
        PerformanceBucket(label,
            currentDates.takeIf { it.isNotEmpty() }?.sumOf { matching[it].orEmpty().sumOf(::value) },
            previousDates.takeIf { it.isNotEmpty() }?.sumOf { matching[it].orEmpty().sumOf(::value) },
            currentDates.firstOrNull { matching[it].orEmpty().isNotEmpty() })
    }
    val rubric = if (exercise == null) null else currentRecords.lastOrNull { it.poseTrend != null }?.poseTrend?.rubricVersion
    fun posture(rows: List<WorkoutRecordUiModel>) = if (rubric == null) emptyList() else rows.filter { it.poseTrend?.rubricVersion == rubric }
        .groupBy { it.date }.toSortedMap().map { (day, rows) ->
            PosePoint(day, rows.map { it.poseTrend!!.score }.average(), rows.size, rows.first().id)
        }
    val previousScores = previousRecords.mapNotNull { it.poseTrend?.takeIf { score -> score.rubricVersion == rubric }?.score }
    return RecordPeriod(start, end, prior, earlierEnd, buckets,
        currentRecords.sumOf(::value).takeIf { currentDays > 0 }, previousRecords.sumOf(::value).takeIf { earlierEnd != null },
        rubric, posture(currentRecords), posture(previousRecords), previousScores.takeIf { it.isNotEmpty() }?.average())
}
