package com.scare.app.ui.records

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.remote.CoachEvidence
import com.scare.app.data.remote.CoachSetScore
import com.scare.app.ui.theme.*
import kotlin.math.roundToInt

internal data class CriterionResult(val label: String, val passed: Int, val checked: Int)
internal data class SetObservation(val text: String, val attention: Boolean = false)

internal fun hasMixedHoldEvidence(row: CoachEvidence): Boolean =
    row.sample == "valid-range" && row.status == "NOT_EVALUABLE" &&
        row.minimumObserved != null && row.maximumObserved != null

internal fun CoachSetScore.evaluatedEvidence() = evidence.filter {
    (it.repetition == null || it.repetition in evaluatedNumbers) && it.status in setOf("MET", "NOT_MET")
}

internal fun measuredCriteria(type: ExerciseType, rows: List<CoachEvidence>): List<CriterionResult> =
    rows.filter { it.status == "MET" || it.status == "NOT_MET" }
        .groupBy { criterionLabel(type, it) }
        .map { (label, items) -> CriterionResult(label, items.count { it.status == "MET" }, items.size) }

internal fun criterionLabel(type: ExerciseType, evidence: CoachEvidence): String = when {
    evidence.metric == "FRONT_KNEE_INWARD" -> "무릎의 안쪽 움직임"
    evidence.metric == "FRONT_KNEE_DIFFERENCE" -> "양쪽 무릎 움직임의 차이"
    evidence.metric == "LEFT_KNEE" && type == ExerciseType.LUNGE -> "왼발을 앞에 뒀을 때 깊이"
    evidence.metric == "RIGHT_KNEE" && type == ExerciseType.LUNGE -> "오른발을 앞에 뒀을 때 깊이"
    evidence.metric.endsWith("KNEE") -> if (type == ExerciseType.PLANK) "무릎 펴짐" else "내려간 깊이"
    evidence.metric == "HIP" -> "엉덩이 굽힘"
    evidence.metric == "ELBOW" && type == ExerciseType.PLANK -> "팔꿈치 받침 자세"
    evidence.metric == "ELBOW" -> if (evidence.sample == "end") "올라온 뒤 팔 펴짐" else "내려갈 때 팔 굽힘"
    evidence.metric == "BODY_ALIGNMENT" -> "몸통 정렬"
    evidence.metric.startsWith("TRUNK") -> "내려갈 때 상체 기울기"
    else -> "자세 기준"
}

internal fun referenceScore(points: Double): String =
    java.text.NumberFormat.getNumberInstance(java.util.Locale.KOREA).apply {
        maximumFractionDigits = 1
    }.format(points.coerceIn(0.0, 100.0)) + "점"

private fun criterionDirection(type: ExerciseType, evidence: CoachEvidence): String? {
    val lower = evidence.referenceMinDeg ?: return null
    val upper = evidence.referenceMaxDeg ?: return null
    val observed = evidence.observed
    val low = (observed ?: evidence.minimumObserved ?: return null) < lower
    val high = (observed ?: evidence.maximumObserved ?: return null) > upper
    if (type == ExerciseType.PUSH_UP && evidence.metric == "ELBOW" && evidence.sample == "lowest" && high)
        return "팔꿈치 굽힘이 참고 범위에 못 미쳤어요"
    if (evidence.metric.endsWith("KNEE") && type != ExerciseType.PLANK) {
        if (low) return "참고 깊이보다 더 내려갔어요"
        if (high) return "참고 깊이까지 닿지 않았어요"
    }
    if (low && (evidence.metric == "BODY_ALIGNMENT" || evidence.metric == "KNEE" && type == ExerciseType.PLANK))
        return "몸을 편 정도가 참고 범위에 못 미쳤어요"
    if (low && evidence.metric == "ELBOW" && evidence.sample == "end") return "올라온 뒤 팔이 덜 펴졌어요"
    if (high && evidence.metric.startsWith("TRUNK")) return "상체가 참고 범위보다 더 기울었어요"
    return when {
        low && high -> "참고 범위의 위아래로 벗어남"
        low -> "참고 범위보다 작음"
        high -> "참고 범위보다 큼"
        else -> null
    }
}

internal fun setObservations(type: ExerciseType, set: CoachSetScore, previous: CoachSetScore?): List<SetObservation> {
    val rows = set.evaluatedEvidence().filter { type == ExerciseType.PLANK || it.repetition != null }
    if (rows.isEmpty() || type == ExerciseType.PLANK && set.score == null) return emptyList()
    val criteria = measuredCriteria(type, rows)
    val recurring = criteria.filter { it.checked > it.passed }
        .maxWithOrNull(compareBy<CriterionResult> { it.checked - it.passed }.thenBy { it.checked })
    return buildList {
        if (type == ExerciseType.PLANK) {
            val span = rows.filter { it.minimumObserved != null && it.maximumObserved != null }
                .maxByOrNull { checkNotNull(it.maximumObserved) - checkNotNull(it.minimumObserved) }
            if (span != null && span.maximumObserved != span.minimumObserved) {
                add(SetObservation("유지 중 가장 크게 달라진 항목 · ${criterionLabel(type, span)}"))
            }
        } else {
            val reps = rows.groupBy { checkNotNull(it.repetition) }
            val complete = reps.values.count { checks -> checks.all { it.status == "MET" } }
            add(SetObservation(if (complete == reps.size) "평가한 ${reps.size}회 모두 확인한 항목의 기준에 맞았어요."
                else "평가한 ${reps.size}회 중 ${complete}회가 확인한 항목의 기준에 맞았어요."))
            if (set.repetitions > reps.size) add(SetObservation("측정 부족 · ${set.repetitions - reps.size}회"))
            if (type != ExerciseType.LUNGE && reps.size >= 4 && set.measuredViews().size <= 1) {
                val half = set.repetitions / 2
                val early = rows.filter { checkNotNull(it.repetition) <= half }
                val late = rows.filter { checkNotNull(it.repetition) > half }
                val earlyByKey = early.groupBy { it.sample to it.metric }
                val lateByKey = late.groupBy { it.sample to it.metric }
                val comparable = earlyByKey.keys.intersect(lateByKey.keys).filter { key ->
                    earlyByKey.getValue(key).size >= 2 && lateByKey.getValue(key).size >= 2
                }
                val criterion = comparable.maxByOrNull { key ->
                    val first = earlyByKey.getValue(key)
                    val last = lateByKey.getValue(key)
                    kotlin.math.abs(first.count { it.status == "MET" }.toDouble() / first.size -
                        last.count { it.status == "MET" }.toDouble() / last.size)
                }
                if (criterion != null) {
                    val first = earlyByKey.getValue(criterion)
                    val last = lateByKey.getValue(criterion)
                    val firstMet = first.count { it.status == "MET" }
                    val lastMet = last.count { it.status == "MET" }
                    if (firstMet * last.size != lastMet * first.size)
                        add(SetObservation("${criterionLabel(type, first.first())} · 초반 ${firstMet}/${first.size}회, 후반 ${lastMet}/${last.size}회 충족"))
                }
            }
        }
        if (recurring != null) {
            val summary = if (type == ExerciseType.PLANK) "참고 범위 벗어남 · ${recurring.label}"
            else "${recurring.label} · 확인 ${recurring.checked}회 중 ${recurring.checked - recurring.passed}회 범위 벗어남"
            add(SetObservation(summary, attention = true))
        }
        if (set.score != null && previous?.score != null && set.measuredViews() == previous.measuredViews()) {
            val delta = set.score.roundToInt() - previous.score.roundToInt()
            val change = when {
                delta > 0 -> "+${delta}점"
                delta < 0 -> "${delta}점"
                else -> "같은 점수"
            }
            add(SetObservation("직전 세트 대비 · ${change}"))
        }
    }
}

private fun CoachSetScore.measuredViews() =
    cameraViews.filterKeys { it in evaluatedNumbers }.values.toSet() + listOfNotNull(cameraView)

@Composable
internal fun SetCriteria(type: ExerciseType, evidence: List<CoachEvidence>, perRepetition: Boolean = false) {
    val results = measuredCriteria(type, evidence)
    if (results.isEmpty()) {
        if (evidence.none(::hasMixedHoldEvidence)) {
            Text("이 구간은 자세를 판단할 만큼 측정되지 않았어요.", color = ScareTextMuted, style = ScareCaption)
            return
        }
    }
    if (perRepetition || type == ExerciseType.PLANK) {
        val matched = results.filter { it.passed == it.checked }.joinToString(", ") { it.label }
        if (matched.isNotEmpty()) Text("기준에 맞음 · $matched", color = ScareTextMuted, style = ScareCaption)
        evidence.filter { it.status == "NOT_MET" }.forEach { item ->
            val reason = criterionDirection(type, item) ?: "다시 볼 항목"
            val points = item.criterionScore?.let { " · 항목 " + referenceScore(it) }.orEmpty()
            Text("${criterionLabel(type, item)} · $reason$points", color = ScareWarning, style = ScareCaption)
        }
        if (type == ExerciseType.PLANK) {
            evidence.filter(::hasMixedHoldEvidence).forEach { item ->
                Text("${criterionLabel(type, item)} · 각도 범위가 참고 기준에 걸쳐 미평가",
                    color = ScareTextMuted, style = ScareCaption)
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        results.forEach { result ->
            val description = "${result.passed}/${result.checked}회 기준 충족"
            Text("${result.label} · $description",
                color = if (result.passed == result.checked) ScareTextMuted else ScareWarning, style = ScareCaption)
        }
    }
}
