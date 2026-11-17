package com.scare.app.ui.records

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.MeasuredSide
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.session.RepetitionPoseMeasurement
import java.time.LocalDate
import java.time.YearMonth

/** Figma examples belong exclusively to the instrumentation host, never production Records. */
internal object RecordsTestFixture {
    val date: LocalDate = LocalDate.of(2026, 10, 31)
    val squat = WorkoutRecordUiModel("squat", ExerciseType.SQUAT, date, "오후 6:30", "완료",
        RecordPerformance.Repetitions(30), 3, 760000,
        listOf(RecordSetUiModel(1, RecordPerformance.Repetitions(10, 10), 9, 1),
            RecordSetUiModel(2, RecordPerformance.Repetitions(10, 10), 8, 2),
            RecordSetUiModel(3, RecordPerformance.Repetitions(10, 10), 9, 1)),
        RecordMovementUiState(26, 4), "무릎이 발끝보다 안쪽으로 들어가는 동작이 3회 감지됐어요.",
        "다음 스쿼트에서는 내려갈 때 무릎이 발끝 방향을 따라가도록 천천히 움직여 보세요.")
    val squatWithPoseAnalysis: WorkoutRecordUiModel
        get() {
            val start = PoseAngleSample(100L, mapOf(PoseAngle.KNEE to 172.0), MeasuredSide.LEFT)
            val lowest = PoseAngleSample(300L, mapOf(PoseAngle.KNEE to 94.0,
                PoseAngle.TRUNK_INCLINATION to 29.0), MeasuredSide.LEFT)
            val end = PoseAngleSample(500L, mapOf(PoseAngle.KNEE to 170.0), MeasuredSide.LEFT)
            val measurement = RepetitionPoseMeasurement(2, 4, MeasuredSide.LEFT, start, lowest, end, false)
            val reps = (1..10).map { number ->
                when (number) {
                    4 -> RecordRepetitionUiModel(number, "상체 기울기가 커졌어요.", measurement)
                    7 -> RecordRepetitionUiModel(number, "깊이가 부족했어요.")
                    else -> RecordRepetitionUiModel(number)
                }
            }
            return WorkoutRecordUiModel("pose-analysis-example", ExerciseType.SQUAT, date, "18:30",
                "예시 데이터", RecordPerformance.Repetitions(30), 3, 760_000L,
                sets = listOf(
                    RecordSetUiModel(1, RecordPerformance.Repetitions(10), 9, 1, score = 92),
                    RecordSetUiModel(2, RecordPerformance.Repetitions(10), 8, 2, score = 78, repetitions = reps),
                    RecordSetUiModel(3, RecordPerformance.Repetitions(10), 9, 1, score = 82)
                ),
                score = 84,
                coaching = RecordCoachingUiModel(
                    strengths = "전체 30회를 완료했고, 1세트에서 일정한 움직임을 유지했어요.",
                    improvements = "2세트 4회에서 상체 기울기가 커졌고, 7회에서 깊이가 부족했어요.",
                    setTrends = "1세트 92점, 2세트 78점, 3세트 82점이었어요.",
                    nextExercise = "내려갈 때 일정한 속도로 움직이고 상체 기울기를 확인해 보세요.",
                    aiSummary = "목표 횟수를 모두 완료했어요. 다음 운동에서는 후반 세트에서도 동작의 일관성을 유지해 보세요."
                ))
        }

    val plank = WorkoutRecordUiModel("plank", ExerciseType.PLANK, date, "오후 7:00", "유지 기록",
        RecordPerformance.HoldSeconds(90), 3, 180000,
        (1..3).map { RecordSetUiModel(it, RecordPerformance.HoldSeconds(30, 30)) })
    fun calendar(selected: LocalDate = date, month: YearMonth = YearMonth.from(selected)) = RecordsCalendarUiState(
        month, selected, setOf(6, 12, 20, 26, 31).map { date.withDayOfMonth(it) }.toSet(),
        RecordsMonthlySummary(12, 18, 4), if (selected == date) listOf(squat, plank) else emptyList())
    fun weekly(filter: ExerciseType? = null) = WeeklyAnalysisUiState(LocalDate.of(2026, 10, 26), filter, 5, 14, 100,
        listOf(0.72f, null, 0.84f, 0.78f, null, 0.91f, 0.86f).mapIndexed { index, ratio ->
            WeeklyRatioUiModel(LocalDate.of(2026, 10, 26).plusDays(index.toLong()), ratio)
        }, RecordMovementUiState(82, 18),
        "스쿼트 수행량은 안정적이지만 무릎 정렬 오류가 반복됐어요. 다음 운동에서는 하강 구간의 무릎 방향을 먼저 확인해 보세요.")
}