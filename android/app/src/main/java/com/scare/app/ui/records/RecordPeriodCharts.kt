package com.scare.app.ui.records

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.theme.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Composable
internal fun RecordPeriodPicker(weekly: Boolean, expanded: Boolean, date: LocalDate, workoutDates: Set<LocalDate>,
    changePeriod: (Boolean) -> Unit, toggleCalendar: () -> Unit, chooseDate: (LocalDate) -> Unit) {
    if (weekly) {
        val monday = date.minusDays(date.dayOfWeek.value.toLong() - 1)
        ChartCard("${monday.monthValue}/${monday.dayOfMonth} ~ ${monday.plusDays(6).monthValue}/${monday.plusDays(6).dayOfMonth}") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ chooseDate(date.minusWeeks(1)) }) { Text("이전 주") }
                TextButton({ chooseDate(date.plusWeeks(1)) }) { Text("다음 주") }
                TextButton(toggleCalendar) { Text(if (expanded) "전체 달력 접기" else "전체 달력 펼치기") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (day in 0L..6L) {
                    val current = monday.plusDays(day)
                    FilterChip(date == current, { chooseDate(current) }, label = {
                        Text("${current.dayOfMonth}${if (current in workoutDates) " •" else ""}")
                    }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(weekly, { changePeriod(true) }, { Text("주간") }, modifier = Modifier.weight(1f))
        FilterChip(!weekly, { changePeriod(false) }, { Text("월간") }, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun RecordPeriodCharts(period: RecordPeriod, exercise: ExerciseType?, changeExercise: (ExerciseType?) -> Unit,
    chooseDate: (LocalDate) -> Unit, openAnalysis: (String) -> Unit) {
    RecordExerciseFilter(exercise, changeExercise)
    val elapsed = exercise == null || exercise == ExerciseType.PLANK
    val title = when (exercise) { null -> "전체 운동 시간"; ExerciseType.PLANK -> "플랭크 인정 유지 시간"; else -> "수행 횟수" }
    ChartCard(title) {
        val current = period.currentTotal
        val previous = period.previousTotal
        Text(current?.let { performance(it, elapsed) } ?: "집계 전", color = ScarePrimary, style = ScareHeadingLarge)
        if (current != null && previous != null) {
            val diff = current - previous
            val signed = if (diff > 0) "+" else if (diff < 0) "−" else ""
            Text("이전 기간 대비 $signed${performance(kotlin.math.abs(diff), elapsed)} · 이전 ${performance(previous, elapsed)}", color = ScareTextMuted)
        }
        Text("${period.start} ~ ${period.end}", style = ScareCaption, color = ScareTextMuted)
        period.previousEnd?.let { Text("비교 기간 ${period.previousStart} ~ $it", style = ScareCaption, color = ScareTextMuted) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("■ 현재 기간", color = ScarePrimary, style = ScareCaption)
            Text("■ 이전 기간", color = ScareTextMuted, style = ScareCaption)
        }
        val peak = period.buckets.maxOfOrNull { maxOf(it.current ?: 0, it.previous ?: 0) }?.coerceAtLeast(1) ?: 1
        Canvas(Modifier.fillMaxWidth().height(112.dp).testTag("record_performance_chart").pointerInput(period) {
            detectTapGestures { position ->
                val index = (position.x / size.width * period.buckets.size).toInt()
                period.buckets.getOrNull(index)?.firstRecordDate?.let(chooseDate)
            }
        }) {
            val step = size.width / period.buckets.size.coerceAtLeast(1)
            val bar = step * .24f
            drawLine(ScareDivider, Offset(0f, size.height - 1), Offset(size.width, size.height - 1))
            period.buckets.forEachIndexed { index, bucket ->
                fun draw(value: Long?, x: Float, color: androidx.compose.ui.graphics.Color) {
                    if (value == null) return
                    val h = (value.toDouble() / peak * (size.height - 4)).toFloat().coerceAtLeast(2f)
                    drawRect(color, Offset(x, size.height - h), Size(bar, h))
                }
                draw(bucket.previous, step * index + step * .2f, ScareTextMuted)
                draw(bucket.current, step * index + step * .54f, ScarePrimary)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            period.buckets.forEach { bucket ->
                val date = bucket.firstRecordDate
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (date != null) TextButton({ chooseDate(date) }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
                        Text(bucket.label, style = ScareCaption)
                    } else Text(bucket.label, color = ScareTextMuted, style = ScareCaption)
                }
            }
        }
        if (period.buckets.any { it.current == null }) Text("막대가 없는 미래 날짜는 집계 전이에요.", color = ScareTextMuted, style = ScareCaption)
    }
    if (exercise != null) ChartCard("자세 점수 추이") {
        val points = period.posture
        if (points.isEmpty()) Text("이 기간에 평가된 기록이 없어요.", color = ScareTextMuted)
        else {
            val count = points.sumOf { it.count }
            val average = points.sumOf { it.score * it.count } / count
            Text("평균 ${average.roundToInt()}점 · 평가 기록 ${count}개", color = ScarePrimary)
            period.previousPoseAverage?.let { before ->
                val delta = average.roundToInt() - before.roundToInt()
                Text("이전 기간 대비 ${if (delta > 0) "+" else ""}${delta}점", color = ScareTextMuted, style = ScareCaption)
            }
            Text("참고 평가 기준 · ${period.rubric}", color = ScareTextMuted, style = ScareCaption)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("● 현재 기간", color = ScarePrimary, style = ScareCaption)
                if (period.previousPosture.isNotEmpty()) Text("● 이전 기간", color = ScareTextMuted, style = ScareCaption)
            }
            val days = maxOf(ChronoUnit.DAYS.between(period.start, period.end),
                period.previousEnd?.let { ChronoUnit.DAYS.between(period.previousStart, it) } ?: 0, 1)
            Canvas(Modifier.fillMaxWidth().height(112.dp).testTag("record_pose_chart").pointerInput(period) {
                detectTapGestures { position ->
                    val nearest = points.minByOrNull { point ->
                        kotlin.math.abs(position.x - chartPoint(point, period.start, days,
                            size.width.toFloat(), size.height.toFloat()).x)
                    }
                    nearest?.let { if (it.count == 1) openAnalysis(it.recordId) else chooseDate(it.date) }
                }
            }) {
                for (line in 0..2) drawLine(ScareDivider, Offset(0f, (size.height - 1) * line / 2), Offset(size.width, (size.height - 1) * line / 2))
                fun series(data: List<PosePoint>, start: LocalDate, color: androidx.compose.ui.graphics.Color) {
                    val coords = data.map { chartPoint(it, start, days, size.width, size.height) }
                    coords.zipWithNext().forEach { (from, to) -> drawLine(color, from, to, 2.dp.toPx(), StrokeCap.Round) }
                    coords.forEach { drawCircle(color, 3.dp.toPx(), it) }
                }
                series(period.previousPosture, period.previousStart, ScareTextMuted)
                series(points, period.start, ScarePrimary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                points.forEach { point ->
                    TextButton({ if (point.count == 1) openAnalysis(point.recordId) else chooseDate(point.date) }) {
                        Text("${point.date.monthValue}/${point.date.dayOfMonth} · ${point.score.roundToInt()}점", style = ScareCaption)
                    }
                }
            }
        }
    }
}

private fun chartPoint(point: PosePoint, start: LocalDate, days: Long, width: Float, height: Float) =
    Offset(5 + (width - 10) * (ChronoUnit.DAYS.between(start, point.date).toFloat() / days),
        5 + (height - 10) * (1 - point.score.toFloat() / 100))

private fun performance(value: Long, time: Boolean): String {
    if (!time) return "${value}회"
    val seconds = value / 1000
    return if (seconds >= 60) "${seconds / 60}분 ${seconds % 60}초" else "${seconds}초"
}

@Composable
internal fun ChartCard(title: String, body: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(ScareRadius.Card), color = ScareSurface) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = ScareText, style = ScareHeadingMedium)
            body()
        }
    }
}
