package com.scare.app.ui.my

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.scare.app.data.settings.BodyMeasurement
import com.scare.app.data.settings.LegacyBodyMeasurementStore
import com.scare.app.data.repository.BodyMeasurementRepository
import com.scare.app.data.repository.BodyMeasurementRequestFailed
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.io.IOException
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private enum class BodyMetric(val title: String, val unit: String, val deltaUnit: String) {
    WEIGHT("몸무게", "kg", "kg"), MUSCLE("근육량", "kg", "kg"), FAT("체지방률", "%", "%p");

    fun from(row: BodyMeasurement) = when (this) {
        WEIGHT -> row.weight
        MUSCLE -> row.muscle
        FAT -> row.fat
    }
}

private enum class BodyPeriod(val title: String) {
    WEEK("주간"), MONTH("1개월"), QUARTER("3개월"), HALF_YEAR("6개월"), ALL("전체");

    fun starts(today: LocalDate): LocalDate? = when (this) {
        WEEK -> today.minusDays(6)
        MONTH -> today.minusMonths(1)
        QUARTER -> today.minusMonths(3)
        HALF_YEAR -> today.minusMonths(6)
        ALL -> null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BodyMeasurementsScreen(accountId: Long, revision: Long, repository: BodyMeasurementRepository?,
    height: String?, onBack: () -> Unit,
    onEditProfile: () -> Unit, modifier: Modifier = Modifier, startOnTrend: Boolean = false) {
    val context = LocalContext.current
    val store = remember(context, accountId) { LegacyBodyMeasurementStore(context, accountId) }
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var rows by remember(store, revision) { mutableStateOf<List<BodyMeasurement>?>(null) }
    var legacy by remember(store, revision) { mutableStateOf<List<BodyMeasurement>>(emptyList()) }
    var legacyNotice by remember(store, revision) { mutableStateOf<String?>(null) }
    var confirmImport by rememberSaveable(accountId, revision) { mutableStateOf(false) }
    var busy by remember(store) { mutableStateOf(false) }
    var failure by remember(store) { mutableStateOf<String?>(null) }
    var reload by remember(store) { mutableIntStateOf(0) }
    var metric by rememberSaveable(accountId) { mutableStateOf(BodyMetric.WEIGHT) }
    var period by rememberSaveable(accountId) { mutableStateOf(BodyPeriod.QUARTER) }
    var showTrend by rememberSaveable(accountId, startOnTrend) { mutableStateOf(startOnTrend) }
    var showAll by rememberSaveable(accountId) { mutableStateOf(false) }
    var detail by rememberSaveable(accountId) { mutableStateOf<String?>(null) }
    var editDate by rememberSaveable(accountId) { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable(accountId) { mutableStateOf(false) }

    LaunchedEffect(store, revision) {
        try {
            legacy = withContext(Dispatchers.IO) { store.read() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            legacyNotice = "기기에 남아 있는 이전 기록을 읽지 못했어요."
        } catch (_: RuntimeException) {
            legacyNotice = "기기에 남아 있는 이전 기록을 읽지 못했어요."
        }
    }

    LaunchedEffect(repository, revision, reload) {
        failure = null
        try {
            rows = repository?.list(revision)?.sortedBy { it.date }
                ?: throw BodyMeasurementRequestFailed(503)
        } catch (error: IOException) {
            failure = bodyRequestMessage(error, "서버에서 측정 기록을 불러오지 못했어요.")
        }
    }

    fun change(defaultError: String, action: suspend (BodyMeasurementRepository) -> Unit) {
        if (busy || repository == null) return
        busy = true
        failure = null
        scope.launch {
            try {
                action(repository)
                editDate = null
                detail = null
            } catch (error: IOException) {
                failure = bodyRequestMessage(error, defaultError)
            } finally {
                busy = false
                confirmDelete = false
                confirmImport = false
            }
        }
    }

    val back: () -> Unit = {
        if (!busy) when {
            editDate != null -> { editDate = null; failure = null }
            showTrend && !startOnTrend -> { showTrend = false; showAll = false }
            else -> onBack()
        }
    }
    BackHandler(onBack = back)
    val editing = editDate
    val entries = rows.orEmpty()
    Surface(modifier.fillMaxSize(), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(back, enabled = !busy) { Text("‹ 뒤로", color = ScarePrimary) }
                Text(if (editing != null) "측정값 기록" else if (showTrend) "신체 변화" else "신체 정보",
                    color = ScareText, style = ScareHeadingMedium)
            }
            if (editing != null && rows != null) {
                BodyMeasurementForm(LocalDate.parse(editing), entries, today, busy, failure, Modifier.weight(1f)) { entry, original ->
                    change("측정 기록을 저장하지 못했어요. 다시 시도해 주세요.") { client ->
                        val originalDate = original.takeIf { date -> entries.any { it.date == date } }
                        val saved = client.save(revision, originalDate, entry)
                        rows = (entries.filterNot { it.date == saved.date || it.date == originalDate } + saved).sortedBy { it.date }
                    }
                }
            } else {
                val from = period.starts(today)
                val samples = entries.filter { it.date <= today && (from == null || it.date >= from) }
                    .mapNotNull { row -> metric.from(row)?.let { row.date to it } }
                val list = if (showTrend && !showAll) samples.map { it.first }.toSet().let { dates ->
                    entries.filter { it.date in dates }
                } else entries
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        if (rows == null) {
                            BodyCard {
                                if (failure == null) {
                                    CircularProgressIndicator(color = ScarePrimary)
                                    Text("측정 기록을 불러오는 중이에요.", color = ScareText)
                                } else {
                                    Text(checkNotNull(failure), color = ScareText)
                                    TextButton({ reload++ }) { Text("다시 불러오기") }
                                }
                            }
                        } else if (!showTrend) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("숫자로 남기는 나의 변화", color = ScareText, style = ScareHeadingLarge)
                                val lastDate = entries.lastOrNull()?.date
                                Text(listOfNotNull(lastDate?.let { "최근 측정 ${dateLabel(it)}" }, height?.let { "키 $it cm" })
                                    .joinToString(" · ").ifEmpty { "첫 측정값을 남겨보세요." }, color = ScareTextMuted)
                                BodyMetric.entries.forEach { kind ->
                                    val observations = entries.mapNotNull(kind::from)
                                    BodyCard(onClick = { metric = kind; showTrend = true }) {
                                        Text(kind.title, color = ScareTextMuted)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(observations.lastOrNull()?.let { "${decimal(it)} ${kind.unit}" } ?: "기록 없음",
                                                color = ScareText, style = ScareHeadingMedium)
                                            if (observations.size > 1) Text(
                                                changeLabel(observations.last() - observations.first(), kind.deltaUnit), color = ScareTextMuted)
                                        }
                                    }
                                }
                                OutlinedButton({ showTrend = true }, Modifier.fillMaxWidth()) { Text("기간별 변화 그래프 보기") }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BodyMetric.entries.forEach { kind ->
                                        FilterChip(metric == kind, { metric = kind }, label = { Text(kind.title) },
                                            colors = bodyChipColors())
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BodyPeriod.entries.forEach { range ->
                                        FilterChip(period == range, { period = range }, label = { Text(range.title) },
                                            colors = bodyChipColors())
                                    }
                                }
                                if (samples.isEmpty()) BodyCard {
                                    Text("선택한 기간의 측정 기록이 없어요.", color = ScareText, style = ScareHeadingMedium)
                                    Text("측정값을 기록하면 그래프에서 변화를 볼 수 있어요.", color = ScareTextMuted)
                                } else {
                                    Text("${dateLabel(from ?: samples.first().first)} – ${dateLabel(today)} · ${samples.size}회 측정",
                                        color = ScareTextMuted, style = ScareCaption)
                                    BodyTrend(samples, metric, period == BodyPeriod.WEEK)
                                }
                            }
                        }
                    }
                    if (rows != null) {
                        if (legacy.isNotEmpty() || legacyNotice != null) item {
                            BodyCard {
                                legacyNotice?.let { Text(it, color = ScareTextMuted) }
                                if (legacy.isNotEmpty()) {
                                    Text("이 휴대폰의 이전 기록 ${legacy.size}건", color = ScareText)
                                    TextButton({ confirmImport = true; failure = null }, enabled = !busy) { Text("서버로 가져오기") }
                                }
                            }
                        }
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(if (showAll) "전체 측정 기록" else "최근 측정 기록", color = ScareText, style = ScareHeadingMedium)
                                if (entries.isNotEmpty()) TextButton({ showAll = !showAll }) { Text(if (showAll) "최근 보기" else "전체 보기") }
                            }
                            if (list.isEmpty()) Text("아직 표시할 측정 기록이 없어요.", color = ScareTextMuted)
                        }
                        items(list.asReversed().let { if (showAll) it else it.take(3) }, key = { it.date.toString() }) { row ->
                            BodyCard(onClick = { detail = row.date.toString() }) {
                                Text(dateLabel(row.date), color = ScareText, style = ScareHeadingMedium)
                                Text(BodyMetric.entries.mapNotNull { kind -> kind.from(row)?.let { "${kind.title} ${decimal(it)} ${kind.unit}" } }
                                    .joinToString(" · "), color = ScareTextMuted, style = ScareCaption)
                            }
                        }
                        if (!showTrend) item { TextButton(onEditProfile) { Text("키 등 기본 신체 정보 수정") } }
                        if (failure != null) item {
                            Text(checkNotNull(failure), color = ScareError)
                            TextButton({ reload++ }, enabled = !busy) { Text("기록 새로고침") }
                        }
                    }
                }
                if (rows != null) ScarePrimaryButton(if (entries.isEmpty()) "첫 측정값 기록하기" else "측정값 기록하기",
                    { editDate = today.toString(); failure = null }, Modifier.fillMaxWidth().padding(top = 10.dp), enabled = !busy)
            }
        }
    }
    val selected = entries.firstOrNull { it.date.toString() == detail }
    if (selected != null && editing == null) AlertDialog(
        onDismissRequest = { if (!busy) { confirmDelete = false; detail = null } },
        title = { Text(if (confirmDelete) "이 측정 기록을 삭제할까요?" else dateLabel(selected.date)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirmDelete) Text("삭제한 측정값은 그래프에서도 사라져요.")
                else BodyMetric.entries.forEach { kind ->
                    kind.from(selected)?.let { Text("${kind.title} ${decimal(it)} ${kind.unit}") }
                }
                failure?.let { Text(it, color = ScareError) }
            }
        },
        confirmButton = {
            TextButton({
                if (confirmDelete) change("측정 기록을 삭제하지 못했어요. 다시 시도해 주세요.") { client ->
                    client.delete(revision, selected.date)
                    rows = entries - selected
                } else { editDate = selected.date.toString(); detail = null; failure = null }
            }, enabled = !busy) { Text(if (confirmDelete) "삭제" else "기록 수정", color = if (confirmDelete) ScareError else ScarePrimary) }
        },
        dismissButton = {
            TextButton({ if (confirmDelete) confirmDelete = false else confirmDelete = true }, enabled = !busy) {
                Text(if (confirmDelete) "취소" else "기록 삭제")
            }
        })

    if (confirmImport) AlertDialog(
        onDismissRequest = { if (!busy) confirmImport = false },
        title = { Text("이전 기록을 서버로 가져올까요?") },
        text = { Text("이 휴대폰의 몸무게·근육량·체지방률 기록을 내 계정에 올려요. 같은 날짜에 이미 서버 기록이 있으면 그 기록이 유지돼요.") },
        confirmButton = {
            TextButton({
                change("이전 기록을 가져오지 못했어요. 다시 시도해 주세요.") { client ->
                    client.importExisting(revision, legacy)
                    rows = client.list(revision).sortedBy { it.date }
                    withContext(Dispatchers.IO) { store.markImported() }
                    legacy = emptyList()
                    legacyNotice = "이전 기록을 가져왔어요."
                }
            }, enabled = !busy) { Text(if (busy) "가져오는 중…" else "가져오기") }
        },
        dismissButton = { TextButton({ confirmImport = false }, enabled = !busy) { Text("취소") } })
}

private fun bodyRequestMessage(error: IOException, fallback: String): String =
    when ((error as? BodyMeasurementRequestFailed)?.status) {
        401, 403 -> "로그인 상태를 확인해 주세요."
        404 -> "기록이 없거나 서버에서 이 기능을 아직 사용할 수 없어요."
        409 -> "이 날짜에 이미 기록이 있어요. 목록을 새로 열어 확인해 주세요."
        else -> fallback
    }

@Composable
private fun BodyMeasurementForm(original: LocalDate, rows: List<BodyMeasurement>, today: LocalDate, busy: Boolean,
    failure: String?, modifier: Modifier, save: (BodyMeasurement, LocalDate) -> Unit) {
    val context = LocalContext.current
    val initial = rows.firstOrNull { it.date == original }
    var dateText by rememberSaveable(original) { mutableStateOf(original.toString()) }
    var weight by rememberSaveable(original) { mutableStateOf(initial?.weight?.toString().orEmpty()) }
    var muscle by rememberSaveable(original) { mutableStateOf(initial?.muscle?.toString().orEmpty()) }
    var fat by rememberSaveable(original) { mutableStateOf(initial?.fat?.toString().orEmpty()) }
    var invalid by rememberSaveable(original) { mutableStateOf(false) }
    val date = LocalDate.parse(dateText)
    val collision = date != original && rows.any { it.date == date }
    fun parse(input: String) = input.trim().replace(',', '.').toDoubleOrNull()
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("측정 날짜", color = ScareText, style = ScareHeadingMedium)
            OutlinedButton({
                DatePickerDialog(context, { _, year, month, day ->
                    dateText = LocalDate.of(year, month + 1, day).toString()
                }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
                    datePicker.maxDate = System.currentTimeMillis()
                }.show()
            }, Modifier.fillMaxWidth(), enabled = !busy) { Text(dateLabel(date)) }
            BodyNumber(BodyMetric.WEIGHT, weight, !busy) { weight = it; invalid = false }
            BodyNumber(BodyMetric.MUSCLE, muscle, !busy) { muscle = it; invalid = false }
            BodyNumber(BodyMetric.FAT, fat, !busy) { fat = it; invalid = false }
            Text("측정하지 않은 항목은 비워 두세요.", color = ScareTextMuted)
            if (collision) Text("이미 이 날짜에 기록이 있어요. 기존 기록을 열어 수정해 주세요.", color = ScareError)
            if (invalid) Text("측정값을 하나 이상 확인해 주세요. 체지방률에는 0~100 사이 숫자를 입력하세요.", color = ScareError)
            failure?.let { Text(it, color = ScareError) }
        }
        ScarePrimaryButton("기록 저장", {
            val entry = BodyMeasurement(date, parse(weight), parse(muscle), parse(fat))
            val badNumber = listOf(weight, muscle, fat).any { it.isNotBlank() && parse(it) == null }
            if (badNumber || !entry.isValid(today)) invalid = true else save(entry, original)
        }, Modifier.fillMaxWidth().padding(top = 10.dp), enabled = !busy && !collision, loading = busy)
    }
}

@Composable
private fun BodyNumber(metric: BodyMetric, value: String, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 12) change(it) }, Modifier.fillMaxWidth(), enabled = enabled,
        label = { Text(metric.title) }, suffix = { Text(metric.unit) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

@Composable
private fun BodyTrend(samples: List<Pair<LocalDate, Double>>, metric: BodyMetric, showWeekday: Boolean) {
    var selectedIndex by remember(samples, metric) { mutableIntStateOf(samples.lastIndex) }
    val selected = samples[selectedIndex]
    val low = samples.minOf { it.second } - 0.5
    val high = samples.maxOf { it.second } + 0.5
    val day = samples.first().first.toEpochDay()
    val duration = (samples.last().first.toEpochDay() - day).coerceAtLeast(1)
    val fractions = remember(samples) {
        samples.map { if (samples.size == 1) 0.5f else (it.first.toEpochDay() - day).toFloat() / duration }
    }
    BodyCard {
        Text("최근 ${metric.title} · ${dateLabel(samples.last().first)}", color = ScareTextMuted, style = ScareCaption)
        Text("${decimal(samples.last().second)} ${metric.unit}", color = ScareText, style = ScareHeadingLarge)
        if (samples.size > 1) Text("기간 내 첫 측정 대비 ${changeLabel(samples.last().second - samples.first().second, metric.deltaUnit)}",
            color = ScareTextMuted)
        Text("${dateLabel(selected.first, showWeekday)} · ${decimal(selected.second)} ${metric.unit}", color = ScarePrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.height(148.dp), verticalArrangement = Arrangement.SpaceBetween) {
                (0..3).forEach { Text(decimal(high - (high - low) * it / 3), color = ScareTextMuted, style = ScareCaption) }
            }
            Canvas(Modifier.weight(1f).height(148.dp)
                .pointerInput(fractions) { detectTapGestures { tap ->
                    val fraction = ((tap.x - 7.dp.toPx()) / (size.width - 14.dp.toPx()).coerceAtLeast(1f))
                    selectedIndex = fractions.indices.minBy { abs(fractions[it] - fraction) }
                } }.semantics { contentDescription = "${metric.title} 변화 그래프, 측정 ${samples.size}건" }) {
                val pad = 7.dp.toPx()
                val chartHeight = (size.height - pad * 2).coerceAtLeast(1f)
                val chartWidth = (size.width - pad * 2).coerceAtLeast(1f)
                for (i in 0..3) {
                    val y = pad + i * chartHeight / 3
                    drawLine(ScareSurfaceRaised, Offset(pad, y), Offset(size.width - pad, y), 1.dp.toPx())
                }
                val points = samples.mapIndexed { index, record ->
                    Offset(pad + fractions[index] * chartWidth, pad + ((high - record.second) / (high - low)).toFloat() * chartHeight)
                }
                points.zipWithNext().forEach { (start, end) -> drawLine(ScarePrimary, start, end, 2.dp.toPx()) }
                points.forEachIndexed { index, point -> drawCircle(ScarePrimary, if (index == selectedIndex) 5.dp.toPx() else 3.dp.toPx(), point) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(dateLabel(samples.first().first, showWeekday), color = ScareTextMuted, style = ScareCaption)
            if (samples.size > 1) Text(dateLabel(samples.last().first, showWeekday), color = ScareTextMuted, style = ScareCaption)
        }
    }
}

@Composable
private fun BodyCard(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(ScareRadius.Card)
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
    if (onClick == null) Surface(shape = shape, color = ScareSurface, content = body)
    else Surface(onClick, shape = shape, color = ScareSurface, content = body)
}

@Composable
private fun bodyChipColors() = FilterChipDefaults.filterChipColors(containerColor = ScareSurfaceRaised,
    labelColor = ScareText, selectedContainerColor = ScarePrimary, selectedLabelColor = ScareBackground)

private fun dateLabel(date: LocalDate, weekday: Boolean = false) =
    date.format(DateTimeFormatter.ofPattern(if (weekday) "MM.dd (E)" else "yyyy.MM.dd", Locale.KOREAN))

private fun decimal(value: Double) = String.format(Locale.ROOT, "%.1f", value)
private fun changeLabel(delta: Double, unit: String) =
    if (abs(delta) < 0.05) "0.0 $unit" else "${if (delta > 0) "+" else "−"}${decimal(abs(delta))} $unit"
