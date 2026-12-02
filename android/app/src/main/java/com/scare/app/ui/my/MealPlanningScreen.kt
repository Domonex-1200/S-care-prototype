package com.scare.app.ui.my

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.scare.app.data.repository.BodyMeasurementRepository
import com.scare.app.data.settings.BodyMeasurement
import com.scare.app.data.repository.MealDiaryRepository
import com.scare.app.data.repository.MealDiaryRequestFailed
import com.scare.app.data.repository.MealDiarySnapshot
import com.scare.app.data.settings.LegacyMealDiaryStore
import com.scare.app.nutrition.*
import com.scare.app.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun MealPlanningScreen(accountId: Long, revision: Long, repository: BodyMeasurementRepository?,
    diaryRepository: MealDiaryRepository, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val legacy = remember(context, accountId) { LegacyMealDiaryStore(context, accountId) }
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    val monday = weekStart(today)
    var chosenDay by remember(today) { mutableStateOf(today) }
    var logDay by remember(today) { mutableStateOf(today) }
    var tab by remember { mutableIntStateOf(0) }
    var shuffle by remember(chosenDay) { mutableIntStateOf(0) }
    var snapshot by remember(diaryRepository, revision) { mutableStateOf<MealDiarySnapshot?>(null) }
    var weights by remember(revision) { mutableStateOf<List<BodyMeasurement>?>(null) }
    var failedDiary by remember(legacy) { mutableStateOf(false) }
    var failedWeights by remember(revision) { mutableStateOf(false) }
    var failedWrite by remember(legacy) { mutableStateOf(false) }
    var conflict by remember(legacy) { mutableStateOf(false) }
    var reloadDiary by remember { mutableIntStateOf(0) }
    var reloadWeights by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<MealEditorRequest?>(null) }
    var delete by remember { mutableStateOf<MealEntry?>(null) }
    var showSources by remember { mutableStateOf(false) }

    BackHandler { if (!saving) onBack() }
    LaunchedEffect(diaryRepository, revision, reloadDiary) {
        failedDiary = false
        try {
            val pending = legacy.readPending()
            snapshot = if (pending == null) diaryRepository.get(revision)
            else diaryRepository.importExisting(revision, pending.first, pending.second).also {
                try {
                    legacy.confirmImport()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: java.io.IOException) {
                    // On next open, the same import ID asks the server for the current snapshot.
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failedDiary = true
        }
    }
    LaunchedEffect(repository, revision, reloadWeights) {
        failedWeights = false
        weights = null
        try {
            weights = repository?.list(revision)
            failedWeights = repository == null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failedWeights = true
        }
    }
    fun persist(change: (MealDiary) -> MealDiary, after: () -> Unit = {}) {
        val previous = snapshot ?: return
        if (saving) return
        val next = change(previous.diary)
        saving = true
        failedWrite = false
        conflict = false
        scope.launch {
            try {
                snapshot = diaryRepository.save(revision, previous.revision, next)
                after()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                conflict = failure is MealDiaryRequestFailed && failure.status == 409
                failedWrite = true
                if (conflict) {
                    snapshot = null
                    reloadDiary++
                }
            } finally {
                saving = false
            }
        }
    }

    Surface(modifier.fillMaxSize(), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onBack, enabled = !saving) { Text("‹ 관리", color = ScarePrimary) }
                TextButton({
                    snapshot = null
                    reloadDiary++
                    reloadWeights++
                }, enabled = !saving && snapshot != null) { Text("새로고침") }
            }
            Text("식단", color = ScareText, style = ScareHeadingLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("식단 추천", "식사 기록").forEachIndexed { index, label ->
                    FilterChip(tab == index, { tab = index }, label = {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(label) }
                    }, modifier = Modifier.weight(1f))
                }
            }
            val current = snapshot?.diary
            if (current == null) {
                Text(if (failedDiary) "서버에서 식사 기록을 불러오지 못했어요." else "식사 기록을 불러오는 중이에요.",
                    color = ScareTextMuted)
                if (failedDiary) TextButton({ reloadDiary++ }) { Text("다시 불러오기") }
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (failedWrite && editor == null) Text(if (conflict) "다른 기기의 변경을 불러왔어요. 확인 후 다시 시도해 주세요."
                        else "서버에 저장하지 못했어요. 다시 시도해 주세요.", color = ScareError)
                    if (tab == 0) {
                        MealCard {
                            Text("식단 목표", style = ScareHeadingMedium, color = ScareText)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MealGoal.entries.forEach { goal ->
                                    FilterChip(current.goal == goal, { persist({ it.copy(goal = goal) }) },
                                        label = { Text(goal.label) }, enabled = !saving)
                                }
                            }
                            Text("제외할 식재료", style = ScareBody, color = ScareText)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MealFood.entries.forEach { food ->
                                    FilterChip(food in current.excluded, {
                                        persist({ diary -> diary.copy(excluded = if (food in diary.excluded)
                                            diary.excluded - food else diary.excluded + food) })
                                    }, label = { Text(food.label) }, enabled = !saving)
                                }
                            }
                        }
                        val review = weeklyMealAdjustment(today, current, weights.orEmpty())
                        MealCard {
                            Text("이번 주 식단 조정", style = ScareHeadingMedium, color = ScareText)
                            Text("${shortDate(monday.minusWeeks(2))}–${shortDate(monday.minusWeeks(1).minusDays(1))} 와 " +
                                "${shortDate(monday.minusWeeks(1))}–${shortDate(monday.minusDays(1))} 비교", color = ScareTextMuted)
                            Text("기록을 완료한 날 · 이전 ${review.earlierDays}일 · 지난주 ${review.recentDays}일", color = ScareTextMuted)
                            review.weightDelta?.let { Text("평균 체중 변화 ${String.format(Locale.KOREA, "%+.2f", it)} kg") }
                            review.earlierKcal?.let { old -> review.recentKcal?.let { fresh ->
                                Text("기록한 하루 평균 ${old.roundToInt()} → ${fresh.roundToInt()} kcal")
                            } }
                            review.recentProtein?.let { Text("지난주 하루 평균 단백질 ${oneDecimal(it)} g") }
                            Text(when {
                                failedWeights -> "체중 기록을 불러오지 못해 기본 분량을 적용했어요."
                                weights == null -> "체중 기록을 확인하는 중이에요."
                                review.status == WeeklyStatus.NOT_ENOUGH_DATA ->
                                    "두 주 각각 식사 완료 5일과 체중 측정 2일이 있으면 조정해요."
                                review.status == WeeklyStatus.LARGE_CHANGE -> "체중 변화 폭이 커서 이번 주는 기본 분량을 유지해요."
                                review.status == WeeklyStatus.LESS -> "체중과 섭취 추세를 반영해 한 끼의 밥 또는 고구마를 기본보다 20g 줄였어요."
                                review.status == WeeklyStatus.MORE -> "체중과 섭취 추세를 반영해 한 끼의 밥 또는 고구마를 기본보다 20g 늘렸어요."
                                else -> "체중과 섭취 추세를 확인했어요. 이번 주는 기본 분량을 유지해요."
                            }, color = ScarePrimary, style = ScareCaption)
                            if (failedWeights) TextButton({ reloadWeights++ }) { Text("체중 기록 다시 불러오기") }
                        }
                        Text("이번 주 점심 후보", color = ScareText, style = ScareHeadingMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("월", "화", "수", "목", "금", "토", "일").forEachIndexed { i, label ->
                                val day = monday.plusDays(i.toLong())
                                FilterChip(chosenDay == day, { chosenDay = day }, label = { Text(label) })
                            }
                        }
                        val options = mealOptions(current, chosenDay, review.grams, shuffle)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${shortDate(chosenDay)} · ${current.goal.label}", color = ScareTextMuted)
                            if (hasMoreMealOptions(current)) TextButton({ shuffle += options.size }) { Text("다른 후보 보기") }
                        }
                        if (options.isEmpty()) Text("조건에 맞는 메뉴가 없어요. 제외 항목을 조정해 보세요.", color = ScareTextMuted)
                        options.forEach { meal ->
                            MealCard {
                                Text(meal.title, color = ScareText, style = ScareHeadingMedium)
                                Text("${meal.grams} g · ${meal.kcal.roundToInt()} kcal · 단백질 ${oneDecimal(meal.protein)} g", color = ScarePrimary)
                                Text(meal.items.joinToString(" · ") { "${it.food.label} ${it.grams}g" }, color = ScareTextMuted)
                                Text(when (current.goal) {
                                    MealGoal.LOSS -> "이 조합은 감량 목표에 맞춰 기본 곡류·고구마 분량을 줄였어요."
                                    MealGoal.MAINTENANCE -> "곡류 또는 고구마에 단백질 식품을 곁들인 한 끼예요."
                                    MealGoal.GAIN -> "기본 조합에 단백질 식품의 분량을 더했어요."
                                }, color = ScareTextMuted, style = ScareCaption)
                                TextButton({
                                    editor = MealEditorRequest(chosenDay, meal = meal)
                                }, enabled = !saving && chosenDay <= today, modifier = Modifier.testTag("meal_log_option")) { Text("먹은 양 기록") }
                            }
                        }
                        Text("한 끼 예시입니다. 조리유·소스는 별도로 계산해 주세요. 알레르기가 있다면 제품의 원재료와 교차 접촉 표시를 확인해 주세요.",
                            color = ScareTextMuted, style = ScareCaption)
                        TextButton({ showSources = !showSources }) { Text("영양 수치 출처 · 식약처 K-FIND") }
                        if (showSources) MealFood.entries.forEach { food ->
                            TextButton({ uri.openUri(food.source) }) { Text(food.label) }
                        }
                    } else {
                        val records = current.entries.filter { it.day == logDay.toEpochDay() }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ logDay = logDay.minusDays(1) }) { Text("‹ 전날") }
                            TextButton({
                                DatePickerDialog(context, { _, y, m, d -> logDay = LocalDate.of(y, m + 1, d) },
                                    logDay.year, logDay.monthValue - 1, logDay.dayOfMonth).apply {
                                    datePicker.maxDate = System.currentTimeMillis()
                                }.show()
                            }) { Text(logDay.toString()) }
                            TextButton({ logDay = logDay.plusDays(1) }, enabled = logDay < today) { Text("다음 날 ›") }
                        }
                        MealCard {
                            Text("하루 섭취 요약", style = ScareHeadingMedium, color = ScareText)
                            Text(if (records.isEmpty()) "이날 식사 기록이 없어요." else mealTotals(records),
                                color = ScarePrimary)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(logDay.toEpochDay() in current.completeDays, {
                                    val day = logDay.toEpochDay()
                                    persist({ diary -> diary.copy(completeDays =
                                        if (it) diary.completeDays + day else diary.completeDays - day) })
                                }, enabled = records.any { it.kcal > 0.0 } && !saving)
                                Text("이날 먹은 내용을 모두 기록했어요", color = ScareText)
                            }
                        }
                        MealSlot.entries.forEach { slot ->
                            val entries = records.filter { it.slot == slot }
                            val recent = current.latestBefore(logDay.toEpochDay(), slot)
                            MealCard {
                                Text(slot.label, color = ScareText, style = ScareHeadingMedium)
                                if (entries.isNotEmpty()) Text(mealTotals(entries), color = ScarePrimary, style = ScareCaption)
                                entries.forEach { entry ->
                                    HorizontalDivider(color = ScareDivider)
                                    Text(entry.name, color = ScareText, style = ScareBody)
                                    Text("${entry.grams?.let { "${it}g · " }.orEmpty()}${mealTotals(listOf(entry))}",
                                        color = ScareTextMuted, style = ScareCaption)
                                    FlowRow {
                                        TextButton({ editor = MealEditorRequest(logDay, original = entry) }, enabled = !saving) { Text("수정") }
                                        TextButton({ delete = entry }, enabled = !saving) { Text("삭제") }
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton({ editor = MealEditorRequest(logDay, slot = slot) }, enabled = !saving) {
                                        Text("${slot.label} 기록")
                                    }
                                    if (recent != null) {
                                        TextButton({ editor = MealEditorRequest(logDay, copyFrom = recent, slot = slot) },
                                            enabled = !saving) { Text("최근 식사 불러오기") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editor?.let { request -> key(request) {
        MealEntryDialog(request, today, saving, snapshot != null, failedWrite, conflict,
            dismiss = { editor = null; failedWrite = false }) { entry ->
            persist({ it.save(entry) }) {
                editor = null
                logDay = LocalDate.ofEpochDay(entry.day)
                tab = 1
            }
        }
    } }
    delete?.let { entry ->
        AlertDialog(onDismissRequest = { if (!saving) delete = null }, title = { Text("식사 기록을 삭제할까요?") },
            text = { Text(when {
                conflict -> "다른 기기의 변경이 있어요. 최신 기록을 확인한 뒤 다시 삭제해 주세요."
                failedWrite -> "삭제하지 못했어요. 다시 시도해 주세요."
                else -> entry.name
            }) },
            confirmButton = { TextButton({ persist({ it.remove(entry) }) { delete = null } },
                enabled = !saving && snapshot != null) { Text("삭제") } },
            dismissButton = { TextButton({ delete = null; failedWrite = false }, enabled = !saving) { Text("취소") } })
    }
}

private data class MealEditorRequest(
    val day: LocalDate,
    val original: MealEntry? = null,
    val meal: MealOption? = null,
    val copyFrom: MealEntry? = null,
    val slot: MealSlot = MealSlot.LUNCH,
)

@Composable
private fun MealEntryDialog(request: MealEditorRequest, today: LocalDate, saving: Boolean, canSave: Boolean, failed: Boolean, conflict: Boolean,
    dismiss: () -> Unit, save: (MealEntry) -> Unit) {
    val original = request.original
    val initial = original ?: request.copyFrom
    val entryId = remember { original?.id ?: UUID.randomUUID().toString() }
    var name by remember { mutableStateOf(initial?.name ?: request.meal?.title.orEmpty()) }
    var day by remember { mutableStateOf(request.day.toString()) }
    var slot by remember { mutableStateOf(original?.slot ?: request.slot) }
    var grams by remember { mutableStateOf(initial?.grams?.toString().orEmpty()) }
    var kcal by remember { mutableStateOf(initial?.kcal?.toString().orEmpty()) }
    var protein by remember { mutableStateOf(initial?.protein?.toString().orEmpty()) }
    var portions by remember { mutableStateOf(request.meal?.items.orEmpty().map { it.grams.toString() }) }
    val date = runCatching { LocalDate.parse(day.trim()) }.getOrNull()?.takeIf { it <= today && it.year >= 1900 }
    val preparedMeal = request.meal?.let { meal ->
        val numbers = portions.map { it.toIntOrNull()?.takeIf { n -> n in 0..2000 } }
        if (numbers.all { it != null } && numbers.filterNotNull().sum() > 0)
            meal.copy(items = meal.items.mapIndexed { i, item -> item.copy(grams = checkNotNull(numbers[i])) })
        else null
    }
    val entry = if (date != null && (grams.isBlank() || grams.toIntOrNull() != null) &&
        (request.meal == null || preparedMeal != null)) {
        MealEntry(entryId, date.toEpochDay(), slot, name.trim(),
            preparedMeal?.grams ?: grams.toIntOrNull(), preparedMeal?.kcal ?: kcal.toDoubleOrNull() ?: Double.NaN,
            preparedMeal?.protein ?: protein.toDoubleOrNull() ?: Double.NaN).takeIf { it.valid }
    } else null
    AlertDialog(onDismissRequest = { if (!saving) dismiss() },
        title = { Text(when {
            original != null -> "식사 기록 수정"
            request.copyFrom != null -> "최근 식사 다시 기록"
            else -> "실제로 먹은 양"
        }) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(day, { day = it.take(10) }, label = { Text("날짜 (YYYY-MM-DD)") },
                    singleLine = true, isError = date == null)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    MealSlot.entries.forEach {
                        FilterChip(slot == it, { slot = it }, label = { Text(it.label) })
                    }
                }
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("식사 이름") }, singleLine = true)
                if (request.meal == null) {
                    MealNumberField(grams, { grams = it }, "먹은 양 g (선택)", false)
                    MealNumberField(kcal, { kcal = it }, "먹은 양의 열량 kcal", true)
                    MealNumberField(protein, { protein = it }, "먹은 양의 단백질 g", true)
                } else {
                    request.meal.items.forEachIndexed { i, portion ->
                        MealNumberField(portions[i], { value ->
                            portions = portions.toMutableList().also { it[i] = value }
                        }, "${portion.food.label} g", false)
                    }
                    preparedMeal?.let {
                        Text("${it.grams} g · ${it.kcal.roundToInt()} kcal · 단백질 ${oneDecimal(it.protein)} g")
                    }
                    Text("먹지 않은 재료는 0g으로 입력해 주세요. 소스나 다른 음식은 식사 기록에서 따로 추가할 수 있어요.",
                        color = ScareTextMuted, style = ScareCaption)
                }
                if (failed) Text(if (conflict) "다른 기기의 변경이 있어요. 최신 기록을 확인한 뒤 다시 저장해 주세요."
                    else "식사 기록을 서버에 저장하지 못했어요.", color = ScareError)
            }
        },
        confirmButton = { TextButton({ entry?.let(save) },
            enabled = entry != null && canSave && !saving) { Text("저장") } },
        dismissButton = { TextButton(dismiss, enabled = !saving) { Text("취소") } })
}

@Composable
private fun MealCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
private fun MealNumberField(value: String, set: (String) -> Unit, label: String, decimal: Boolean) {
    OutlinedTextField(value, { set(it.take(8)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
}

private val mealDateFormat = DateTimeFormatter.ofPattern("M.d")
private fun shortDate(date: LocalDate) = mealDateFormat.format(date)
private fun oneDecimal(n: Double) = String.format(Locale.KOREA, "%.1f", n)
private fun mealTotals(entries: List<MealEntry>) =
    "${entries.sumOf { it.kcal }.roundToInt()} kcal · 단백질 ${oneDecimal(entries.sumOf { it.protein })} g"
