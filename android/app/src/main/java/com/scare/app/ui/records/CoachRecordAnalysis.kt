package com.scare.app.ui.records

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scare.app.data.remote.CoachSetScore
import com.scare.app.presentation.records.AiFeedbackViewModel
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.CameraView
import com.scare.app.data.remote.CameraViewScore
import com.scare.app.data.remote.AiFeedbackEvaluation
import com.scare.app.ui.theme.*

internal data class CoachReference(val set: Int, val repetition: Int?) {
    val label: String get() = if (repetition == null) "${set}세트" else "${set}세트 · ${repetition}회"
}
private val evidencePattern = Regex("s([1-9][0-9]{0,2})(?:-r([1-9][0-9]{0,3}))?-[a-z-]+-[A-Z_]+")
internal fun coachReference(evidenceId: String): CoachReference? = evidencePattern.matchEntire(evidenceId)?.let {
    CoachReference(it.groupValues[1].toInt(), it.groupValues[2].toIntOrNull())
}

@Composable
internal fun CoachRecordAnalysis(viewModel: AiFeedbackViewModel, recordId: Long, record: WorkoutRecordUiModel) {
    DisposableEffect(viewModel, recordId) { viewModel.open(recordId); onDispose { viewModel.leave() } }
    val state by viewModel.state.collectAsState()
    val evaluation = state.evaluation?.takeIf { it.recordId == recordId }
    val analyzed = evaluation?.sets.orEmpty().associateBy { it.number }
    val numbers = (record.sets.map { it.number } + analyzed.keys).distinct().sorted()
    var expanded by rememberSaveable(recordId) { mutableStateOf<Int?>(null) }
    var repetition by rememberSaveable(recordId) { mutableStateOf<Int?>(null) }
    var detailedCriteria by rememberSaveable(recordId, expanded) { mutableStateOf(false) }
    var jump by remember(recordId) { mutableIntStateOf(0) }
    if (record.goal != null || record.timing != null) ChartCard("운동 기록") {
        record.goal?.let { goal ->
            val target = goal.repetitionsPerSet?.let { "${it.toLong() * goal.setCount}회" }
                ?: goal.holdDurationMsPerSet?.let { performanceText(RecordPerformance.HoldMilliseconds(it * goal.setCount)) }
            Text("목표 · ${goal.setCount}세트${target?.let { " · $it" }.orEmpty()}", color = ScareTextMuted)
            Text("수행 · ${record.completedSets ?: 0}세트 · ${performanceText(record.performance)}", color = ScareText)
        }
        record.timing?.let { timing ->
            Text("세션 전체 경과 · ${recordDuration(timing.elapsedMs)}", color = ScareTextMuted)
            Text("실제 운동 · ${recordDuration(timing.activeMs)}", color = ScareTextMuted)
            Text("운동과 세트 사이 휴식 · ${recordDuration(timing.activeWithRestMs)}", color = ScareTextMuted)
        }
    }
    ChartCard("전체 자세 점수") {
        val score = if (evaluation == null) record.poseTrend?.score else evaluation.pilotScore
        if (evaluation?.viewScores.orEmpty().isEmpty() || score != null) {
            Text(score?.let { "$it 점" } ?: if (state.loading) "평가 불러오는 중" else "평가 없음",
                color = ScarePrimary, style = ScareHeadingLarge)
        }
        CameraViewScores(evaluation?.viewScores.orEmpty(), record.exerciseType)
        if (score == null) evaluation?.let { MissingScoreExplanation(workoutScoreUnavailableReason(it)) }
        val setResults = evaluation?.sets.orEmpty()
        if (setResults.isNotEmpty()) {
            val setsEvaluated = setResults.count { it.score != null }
            Text("평가 세트 $setsEvaluated/${setResults.size}", color = ScareTextMuted)
            if (setResults.any { it.holdMs == null }) Text(
                "평가 회차 ${setResults.sumOf { it.evaluated }}/${setResults.sumOf { it.repetitions }}회", color = ScareTextMuted)
        }
        Text("${record.date} · ${record.timeLabel} · ${performanceText(record.performance)}", color = ScareTextMuted)
        if (record.isDemo) Text("예시 운동 기록", color = ScareWarning, style = ScareCaption)
        if (score != null || setResults.isNotEmpty()) Text("측정된 동작을 기준으로 계산한 자세 참고 점수예요.",
            color = ScareTextMuted, style = ScareCaption)
    }
    Text("세트별 분석", color = ScareText, style = ScareHeadingMedium)
    if (numbers.isEmpty()) Text("저장된 세트 측정값이 없어요.", color = ScareTextMuted, style = ScareCaption)
    numbers.forEach { number ->
        val score = analyzed[number]
        val set = record.sets.firstOrNull { it.number == number }
        val requester = remember(number) { BringIntoViewRequester() }
        Surface(Modifier.fillMaxWidth().bringIntoViewRequester(requester).testTag("coach_set_$number"),
            color = ScareSurface, shape = androidx.compose.foundation.shape.RoundedCornerShape(ScareRadius.Card)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton({ expanded = if (expanded == number) null else number; repetition = null }, Modifier.fillMaxWidth()) {
                    Text("${number}세트", Modifier.weight(1f), color = ScareText)
                    Text(score?.let(::setScoreText) ?: "미평가", color = ScarePrimary)
                    Text(if (expanded == number) "  ▴" else "  ▾", color = ScareTextMuted)
                }
                if (score?.holdMs != null) Text("인정 유지 ${score.holdMs / 1000.0}초", color = ScareTextMuted, style = ScareCaption)
                if (score != null) {
                    val observations = remember(record.exerciseType, score, analyzed[number - 1]) {
                        setObservations(record.exerciseType, score, analyzed[number - 1])
                    }
                    if (observations.isEmpty() && score.holdMs == null)
                        Text("평가한 회차 ${score.evaluated}/${score.repetitions}회", color = ScareTextMuted, style = ScareCaption)
                    (if (expanded == number) observations else observations.take(1)).forEach { observation ->
                        Text(observation.text, color = if (observation.attention) ScareWarning else ScareTextMuted, style = ScareCaption)
                    }
                    if (expanded == number && score.holdMs == null)
                        MissingScoreExplanation(setScoreUnavailableReason(score))
                    if (expanded == number && score.score != null && score.holdMs == null) {
                        TextButton({ detailedCriteria = !detailedCriteria }) {
                            Text(if (detailedCriteria) "세트 기준 닫기" else "세트 기준 자세히", color = ScarePrimary)
                        }
                        if (detailedCriteria) SetCriteria(record.exerciseType, score.evaluatedEvidence())
                    }
                }
                if (expanded == number) CoachSetDetails(record.exerciseType, set, score, repetition) { repetition = it }
            }
        }
        LaunchedEffect(jump, expanded) {
            if (jump > 0 && expanded == number) requester.bringIntoView()
        }
    }
    AiFeedbackPanel(viewModel, recordId, manageRecord = false, onEvidence = { id ->
        coachReference(id)?.takeIf { it.set in numbers }?.let {
            expanded = it.set
            repetition = it.repetition
            jump++
        }
    })
}

private fun recordDuration(ms: Long): String {
    val seconds = ms / 1_000L
    return "${seconds / 60}분 ${seconds % 60}초"
}

@Composable
private fun CoachSetDetails(type: ExerciseType, set: RecordSetUiModel?, score: CoachSetScore?, selected: Int?, select: (Int) -> Unit) {
    val count = score?.repetitions ?: (set?.performance as? RecordPerformance.Repetitions)?.count ?: 0
    val byRep = remember(score) { score?.evidence.orEmpty().groupBy { it.repetition } }
    if (count == 0) {
        if (set != null) Text(performanceText(set.performance), color = ScareText)
        score?.cameraView?.let { view ->
            Text(cameraViewLabel(view), color = ScareTextMuted, style = ScareCaption)
        }
        score?.let { MissingScoreExplanation(setScoreUnavailableReason(it)) }
        SetCriteria(type, score?.evidence?.takeIf { score.score != null || it.any(::hasMixedHoldEvidence) }.orEmpty())
        return
    }
    val active = selected?.coerceIn(1, count) ?: score?.evaluatedNumbers?.firstOrNull() ?: 1
    val page = (active - 1) / 16
    val first = 1 + page * 16
    if (count > 16) FlowRow {
        TextButton({ select(first - 1) }, enabled = first > 1) { Text("이전 회차") }
        TextButton({ select(first + 16) }, enabled = first + 16 <= count) { Text("다음 회차") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (number in first..minOf(first + 15, count)) {
            val evaluated = number in score?.evaluatedNumbers.orEmpty()
            val improvement = evaluated && byRep[number].orEmpty().any { it.status == "NOT_MET" }
            FilterChip(number == active, { select(number) }, label = {
                Text("${number}회${if (improvement) " ▲" else if (!evaluated) " ·" else ""}")
            }, colors = FilterChipDefaults.filterChipColors(labelColor = if (improvement) ScareWarning else ScareText))
        }
    }
    if (score == null || score.evaluated < count || score.evidence.any { it.status == "NOT_MET" })
        Text("▲ 다시 볼 회차 · 점은 측정 부족", color = ScareTextMuted, style = ScareCaption)
    val points = score?.repetitionScores?.get(active)?.let(::referenceScore)
    Text("${active}회차 · ${points ?: if (active in score?.evaluatedNumbers.orEmpty()) "평가 완료" else "미평가"}",
        color = ScarePrimary, modifier = Modifier.testTag("coach_repetition_score"))
    score?.cameraViews?.get(active)?.let { view ->
        Text(cameraViewLabel(view), color = ScareTextMuted, style = ScareCaption)
        cameraEvaluationNote(view)?.let {
            Text(it, color = ScareTextMuted, style = ScareCaption)
            return
        }
    }
    SetCriteria(type, byRep[active].orEmpty().takeIf { active in score?.evaluatedNumbers.orEmpty() }.orEmpty(),
        perRepetition = true)
}

private val legacyObservation = Regex("""^\d+세트[^°\n]*°(?::[^.\n]*)?\.\s+""")
internal fun coachingMessage(message: String): String = message.replaceFirst(legacyObservation, "")

@Composable
internal fun ResultCoachSummary(viewModel: AiFeedbackViewModel, recordId: Long, type: ExerciseType) {
    DisposableEffect(viewModel, recordId) { viewModel.open(recordId, generateOnCompletion = true); onDispose { viewModel.leave() } }
    val state by viewModel.state.collectAsState()
    val evaluation = state.evaluation?.takeIf { it.recordId == recordId }
    var expandedSet by rememberSaveable(recordId) { mutableStateOf<Int?>(null) }
    var repetition by rememberSaveable(recordId) { mutableStateOf<Int?>(null) }
    val scoreDetails = remember(recordId) { BringIntoViewRequester() }
    var jump by remember(recordId) { mutableIntStateOf(0) }
    ChartCard("전체 자세 점수") {
        if (evaluation?.viewScores.orEmpty().isEmpty() || evaluation?.pilotScore != null) Text(evaluation?.pilotScore?.let { "$it 점" }
            ?: when {
                state.problem != null && evaluation == null -> "평가를 불러오지 못했어요."
                state.loading && evaluation == null -> "자세 점수를 확인하는 중이에요."
                else -> "전체 점수 미평가"
            },
            color = ScarePrimary, style = ScareHeadingMedium)
        CameraViewScores(evaluation?.viewScores.orEmpty(), type)
        evaluation?.let { MissingScoreExplanation(workoutScoreUnavailableReason(it)) }
        evaluation?.sets?.takeIf { it.isNotEmpty() }?.let { sets ->
            Text("평가 세트 ${sets.count { it.score != null }}/${sets.size}", color = ScareTextMuted, style = ScareCaption)
            val completed = sets.sumOf { it.repetitions }
            if (completed > 0) {
                Text("자세를 평가한 횟수 ${sets.sumOf { it.evaluated }}/${completed}회", color = ScareTextMuted, style = ScareCaption)
            }
            if (evaluation?.pilotScore != null) Text(if (type == ExerciseType.PLANK) "평가된 유지 세트의 평균이에요. 판단이 어려운 항목은 점수에서 제외돼요."
                else "같은 촬영 방향에서 평가된 회차 점수를 바탕으로 계산해요.",
                color = ScareTextMuted, style = ScareCaption)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sets.forEach { set ->
                    FilterChip(expandedSet == set.number, {
                        expandedSet = if (expandedSet == set.number) null else set.number
                        repetition = null
                    },
                        label = { Text("${set.number}세트 · ${setScoreText(set)}") })
                }
            }
            sets.firstOrNull { it.number == expandedSet }?.let { set ->
                Column(Modifier.bringIntoViewRequester(scoreDetails), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (set.holdMs == null) MissingScoreExplanation(setScoreUnavailableReason(set))
                    CoachSetDetails(type, null, set, repetition) { repetition = it }
                }
            }
        }
        if (evaluation?.pilotScore != null) Text("카메라로 확인한 자세의 참고 점수예요.", color = ScareTextMuted, style = ScareCaption)
    }
    AiFeedbackPanel(viewModel, recordId, manageRecord = false, onEvidence = { id ->
        coachReference(id)?.let {
            expandedSet = it.set
            repetition = it.repetition
            jump++
        }
    })
    LaunchedEffect(jump) {
        if (jump > 0) scoreDetails.bringIntoView()
    }
}

@Composable
private fun CameraViewScores(scores: List<CameraViewScore>, type: ExerciseType) {
    scores.forEach { row ->
        val count = if (type == ExerciseType.PLANK) "${row.evaluated}세트" else "${row.evaluated}회"
        Text("${cameraViewLabel(row.view)} · ${referenceScore(row.score)} · $count 평가",
            color = ScarePrimary, style = ScareBody)
    }
}

private fun cameraViewLabel(view: CameraView): String = when (view) {
    CameraView.FRONT -> "정면"
    CameraView.SIDE -> "측면"
    CameraView.OBLIQUE -> "반측면"
    CameraView.MIXED -> "촬영 방향 불확실"
    CameraView.UNCONFIRMED -> "촬영 방향 확인 부족"
}

private fun setScoreText(set: CoachSetScore): String {
    set.score?.let { return referenceScore(it) }
    return if (set.hasMultipleEvaluatedViews()) "방향별 평가" else "미평가"
}

@Composable
private fun MissingScoreExplanation(reason: String?) {
    reason?.let { Text(it, color = ScareTextMuted, style = ScareCaption) }
}

internal fun workoutScoreUnavailableReason(evaluation: AiFeedbackEvaluation): String? {
    if (evaluation.pilotScore != null) return null
    if (evaluation.viewScores.map { it.view }.distinct().size > 1) {
        return "정면과 측면에서 평가한 동작은 촬영 방향별 점수로 확인할 수 있어요."
    }
    val sets = evaluation.sets
    if (sets.isEmpty()) {
        return if (evaluation.pending) null else "이 기록에 자세 점수를 계산할 수 있는 관절 측정값이 없어요."
    }
    if (sets.size == 1) return setScoreUnavailableReason(sets.single())
    val minimum = minimumCoverage(sets.size)
    val scored = sets.count { it.score != null }
    return if (scored < minimum)
        "${sets.size}세트 중 ${scored}세트를 평가했어요. 전체 점수에는 ${minimum}세트 이상이 필요해요."
    else null
}

internal fun setScoreUnavailableReason(set: CoachSetScore): String? {
    if (set.score != null) return null
    if (set.holdMs != null) {
        val note = set.cameraView?.let(::cameraEvaluationNote)
        return note ?: if (set.evidence.any(::hasMixedHoldEvidence))
            "유지 시간은 기록됐어요. 관측 각도 범위가 참고 기준에 걸쳐 있어 세트 점수를 보류했어요."
        else "유지 시간은 기록됐어요. 점수를 계산할 만큼 유효한 자세 관측이 모이지 않았어요."
    }
    if (set.hasMultipleEvaluatedViews()) return "한 세트의 정면과 측면 동작은 촬영 방향별 점수에서 확인할 수 있어요."
    if (set.repetitions == 0) return null
    val minimum = maxOf(minOf(2, set.repetitions), minimumCoverage(set.repetitions))
    if (set.evaluated >= minimum) return null
    if (set.cameraViews.size == set.repetitions &&
        set.cameraViews.values.all { it == CameraView.OBLIQUE || it == CameraView.UNCONFIRMED }
    ) return "반측면이거나 촬영 방향이 불확실해 횟수만 기록했어요."
    return "${set.repetitions}회 중 ${set.evaluated}회의 자세를 평가했어요. 세트 점수에는 ${minimum}회 이상이 필요해요."
}

private fun CoachSetScore.hasMultipleEvaluatedViews(): Boolean =
    evaluatedNumbers.mapNotNull(cameraViews::get).distinct().size > 1

// Matches the reference scoring rubric. The server remains the source of the score.
private fun minimumCoverage(count: Int) = (7 * count + 9) / 10

private fun cameraEvaluationNote(view: CameraView): String? = when (view) {
    CameraView.OBLIQUE -> "반측면에서 측정한 동작이에요. 자세 점수는 미평가예요."
    CameraView.MIXED -> "유지 시간은 기록했어요. 촬영 방향이 달라졌거나 일부 구간에서 확인되지 않아 자세 점수는 미평가예요."
    CameraView.UNCONFIRMED -> "촬영 방향이 확인되지 않아 자세 점수는 미평가예요."
    else -> null
}
