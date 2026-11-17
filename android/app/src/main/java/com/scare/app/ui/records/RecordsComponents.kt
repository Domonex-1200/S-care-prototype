package com.scare.app.ui.records

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun RecordsPage(modifier: Modifier, tag: String, bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.testTag(tag), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 20.dp, bottom = 16.dp).testTag("records_scroll"),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            bottomBar?.invoke()
        }
    }
}

@Composable
internal fun RecordsHeading(title: String, onBack: () -> Unit) {
    val description = stringResource(R.string.records_back)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FilledIconButton(onBack, Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .testTag("records_back").semantics { contentDescription = description },
            shape = RoundedCornerShape(12.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = ScareSurfaceRaised)) {
            Text("←", color = ScareText, fontSize = 20.sp, modifier = Modifier.clearAndSetSemantics {})
        }
        Text(title, Modifier.weight(1f).padding(start = 10.dp), color = ScareText,
            style = ScareHeadingMedium.copy(fontSize = 17.sp))
    }
}

@Composable
internal fun RecordsTitle(eyebrow: String, title: String, subtitle: String) {
    Text(eyebrow, color = ScarePrimary, style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
    Text(title, color = ScareText, style = ScareHeadingLarge.copy(fontSize = 26.sp, lineHeight = 36.4.sp))
    Text(subtitle, color = ScareTextMuted, style = ScareCaption)
}

/** Compact 64dp Records specimen, distinct from the existing 90dp live/result metric. */
@Composable
internal fun RecordsMetrics(values: List<Pair<String, String>>, highlightFirst: Boolean = false) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f
        @Composable fun Metric(index: Int, value: Pair<String, String>, modifier: Modifier) {
            Surface(modifier.heightIn(min = 64.dp).semantics(mergeDescendants = true) {},
                color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
                Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                    Text(value.first, color = if (highlightFirst && index == 0) ScarePrimary else ScareText,
                        style = ScareHeadingMedium.copy(fontSize = 17.sp))
                    Text(value.second, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
                }
            }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEachIndexed { index, value -> Metric(index, value, Modifier.fillMaxWidth()) }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEachIndexed { index, value -> Metric(index, value, Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun RecordsSection(title: String) {
    Text(title, color = ScareText, style = ScareHeadingMedium.copy(fontSize = 15.sp))
}

@Composable
internal fun RecordsMovementSummary(movements: RecordMovementUiState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(movements.normalCount, R.string.records_normal, ScareSuccess),
            Triple(movements.abnormalCount, R.string.records_abnormal, ScareError)).forEach { (count, label, color) ->
            Surface(Modifier.weight(1f), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.records_repetitions, count), color = color,
                        style = ScareHeadingMedium.copy(fontSize = 20.sp))
                    Text(stringResource(label), color = ScareTextMuted, style = ScareCaption)
                }
            }
        }
    }
}

@Composable
internal fun performanceText(performance: RecordPerformance, includeTarget: Boolean = false): String = when (performance) {
    is RecordPerformance.HoldMilliseconds -> stringResource(R.string.records_precise_seconds,
        java.math.BigDecimal.valueOf(performance.milliseconds, 3).stripTrailingZeros().toPlainString())
    is RecordPerformance.Repetitions -> if (includeTarget && performance.target != null)
        stringResource(R.string.records_rep_target, performance.count, performance.target)
        else stringResource(R.string.records_repetitions, performance.count)
    is RecordPerformance.HoldSeconds -> if (includeTarget && performance.targetSeconds != null)
        stringResource(R.string.records_hold_target, performance.seconds, performance.targetSeconds)
        else stringResource(R.string.records_seconds, performance.seconds)
}

internal fun recordDateLabel(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("M월 d일", Locale.KOREAN))
/** Records v2 raised 74dp note; the live FeedbackNote specimen uses a different surface and height. */
@Composable
internal fun RecordsNote(title: String, message: String) {
    Surface(Modifier.fillMaxWidth().heightIn(min = 74.dp).semantics(mergeDescendants = true) {},
        color = ScareSurfaceRaised, shape = RoundedCornerShape(ScareRadius.Card)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = ScarePrimary, style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
            Text(message, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
        }
    }
}