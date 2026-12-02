package com.scare.app.nutrition

import com.scare.app.data.settings.BodyMeasurement
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

internal enum class MealGoal(val label: String, val stapleGrams: Int, val extraProteinGrams: Int) {
    LOSS("감량", 150, 0),
    MAINTENANCE("유지", 180, 0),
    GAIN("근육 증가", 200, 30)
}

/** K-FIND food codes identify the reference preparation and the values per 100 g. */
internal enum class MealFood(val label: String, val code: String, val kcal: Double, val protein: Double) {
    RICE("현미밥", "D101-050000000-0001", 172.0, 3.1),
    SWEET_POTATO("찐 고구마", "R102-006000049-0000", 163.0, 1.08),
    CHICKEN("조미훈제 닭가슴살", "R109-008000417-0000", 114.0, 24.11),
    TOFU("두부", "P106-001000100-0001", 97.0, 9.62),
    EGG("삶은 달걀", "D327-758010000-0001", 150.0, 12.8),
    BROCCOLI("데친 브로콜리", "R106-092000047-0000", 26.0, 3.2);

    val source get() = "https://various.foodsafetykorea.go.kr/nutrient/general/food/detail.do?searchFoodCd=$code"
}

internal data class MealServing(val food: MealFood, val grams: Int)
internal data class MealOption(val title: String, val items: List<MealServing>) {
    val grams get() = items.sumOf { it.grams }
    val kcal get() = items.sumOf { it.food.kcal * it.grams / 100.0 }
    val protein get() = items.sumOf { it.food.protein * it.grams / 100.0 }
}

internal enum class MealSlot(val label: String) { BREAKFAST("아침"), LUNCH("점심"), DINNER("저녁"), SNACK("간식") }

internal data class MealEntry(
    val id: String,
    val day: Long,
    val slot: MealSlot,
    val name: String,
    val grams: Int?,
    val kcal: Double,
    val protein: Double
) {
    val valid get() = id.isNotBlank() && name.isNotBlank() && name.length <= 80 &&
        (grams == null || grams in 1..5000) && kcal.isFinite() && kcal in 0.0..10000.0 &&
        protein.isFinite() && protein in 0.0..1000.0
}

internal data class MealDiary(
    val goal: MealGoal = MealGoal.MAINTENANCE,
    val excluded: Set<MealFood> = emptySet(),
    val entries: List<MealEntry> = emptyList(),
    val completeDays: Set<Long> = emptySet()
) {
    fun latestBefore(day: Long, slot: MealSlot): MealEntry? =
        entries.asReversed().asSequence().filter { it.day < day && it.slot == slot }.maxByOrNull { it.day }

    fun save(entry: MealEntry) = copy(entries = entries.filterNot { it.id == entry.id } + entry,
        completeDays = completeDays - entry.day - (entries.firstOrNull { it.id == entry.id }?.day ?: entry.day))

    fun remove(entry: MealEntry) = copy(entries = entries.filterNot { it.id == entry.id },
        completeDays = completeDays - entry.day)
}

private data class MealTemplate(val title: String, val staple: MealFood, val mains: List<MealServing>)

private val meals = listOf(
    MealTemplate("닭가슴살 현미밥 한상", MealFood.RICE,
        listOf(MealServing(MealFood.CHICKEN, 120), MealServing(MealFood.BROCCOLI, 100))),
    MealTemplate("두부 달걀 덮밥", MealFood.RICE,
        listOf(MealServing(MealFood.TOFU, 140), MealServing(MealFood.EGG, 50), MealServing(MealFood.BROCCOLI, 80))),
    MealTemplate("닭가슴살 고구마 한상", MealFood.SWEET_POTATO,
        listOf(MealServing(MealFood.CHICKEN, 130), MealServing(MealFood.BROCCOLI, 100))),
    MealTemplate("두부 브로콜리 현미볼", MealFood.RICE,
        listOf(MealServing(MealFood.TOFU, 200), MealServing(MealFood.BROCCOLI, 130))),
    MealTemplate("달걀 고구마 한상", MealFood.SWEET_POTATO,
        listOf(MealServing(MealFood.EGG, 100), MealServing(MealFood.BROCCOLI, 120))),
    MealTemplate("두부 고구마 한상", MealFood.SWEET_POTATO,
        listOf(MealServing(MealFood.TOFU, 190), MealServing(MealFood.BROCCOLI, 120))),
    MealTemplate("닭가슴살 달걀 현미볼", MealFood.RICE,
        listOf(MealServing(MealFood.CHICKEN, 100), MealServing(MealFood.EGG, 50))),
    MealTemplate("달걀 브로콜리 현미볼", MealFood.RICE,
        listOf(MealServing(MealFood.EGG, 100), MealServing(MealFood.BROCCOLI, 130)))
)

private fun eligibleMeals(diary: MealDiary) =
    meals.filter { it.staple !in diary.excluded && it.mains.none { serving -> serving.food in diary.excluded } }

private const val MealPageSize = 3

internal fun hasMoreMealOptions(diary: MealDiary) = eligibleMeals(diary).size > MealPageSize

internal fun mealOptions(diary: MealDiary, day: LocalDate, adjustment: Int, start: Int = 0): List<MealOption> {
    val allowed = eligibleMeals(diary)
    if (allowed.isEmpty()) return emptyList()
    val offset = Math.floorMod(day.toEpochDay() + start, allowed.size.toLong()).toInt()
    return (allowed.drop(offset) + allowed.take(offset)).take(MealPageSize).map { meal ->
        val mains = meal.mains.mapIndexed { index, item ->
            if (index == 0) item.copy(grams = item.grams + diary.goal.extraProteinGrams) else item
        }
        MealOption(meal.title, listOf(MealServing(meal.staple, diary.goal.stapleGrams + adjustment.coerceIn(-20, 20))) + mains)
    }
}

internal fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

internal enum class WeeklyStatus { NOT_ENOUGH_DATA, LARGE_CHANGE, HOLD, LESS, MORE }
internal data class WeeklyMealAdjustment(
    val status: WeeklyStatus,
    val recentDays: Int,
    val earlierDays: Int,
    val weightDelta: Double?,
    val recentKcal: Double?,
    val earlierKcal: Double?,
    val recentProtein: Double?
) {
    val grams get() = when (status) {
        WeeklyStatus.LESS -> -20
        WeeklyStatus.MORE -> 20
        else -> 0
    }
}

/** Compares the last two completed weeks. Incomplete days are never treated as zero intake. */
internal fun weeklyMealAdjustment(
    today: LocalDate, diary: MealDiary, measurements: List<BodyMeasurement>
): WeeklyMealAdjustment {
    val end = weekStart(today)
    val recent = end.minusWeeks(1)
    val earlier = end.minusWeeks(2)
    val entriesByDay = diary.entries.filter { it.valid }.groupBy { it.day }
    fun diaryDays(from: LocalDate, until: LocalDate) = diary.completeDays.filter {
        it in from.toEpochDay() until until.toEpochDay() && entriesByDay[it].orEmpty().any { record -> record.kcal > 0.0 }
    }
    fun weights(from: LocalDate, until: LocalDate) = measurements
        .filter { it.date >= from && it.date < until && it.weight?.let { w -> w.isFinite() && w > 0.0 } == true }
        .distinctBy { it.date }.mapNotNull { it.weight }
    val last = diaryDays(recent, end)
    val prior = diaryDays(earlier, recent)
    val lastWeights = weights(recent, end)
    val priorWeights = weights(earlier, recent)
    val lastKcal = last.map { entriesByDay.getValue(it).sumOf(MealEntry::kcal) }.average().takeIf(Double::isFinite)
    val priorKcal = prior.map { entriesByDay.getValue(it).sumOf(MealEntry::kcal) }.average().takeIf(Double::isFinite)
    val protein = last.map { entriesByDay.getValue(it).sumOf(MealEntry::protein) }.average().takeIf(Double::isFinite)
    val comparableWeights = lastWeights.size >= 2 && priorWeights.size >= 2
    val delta = if (comparableWeights) lastWeights.average() - priorWeights.average() else null
    val status = if (delta == null || last.size < 5 || prior.size < 5 || lastKcal == null || priorKcal == null) {
        WeeklyStatus.NOT_ENOUGH_DATA
    } else {
        val relativeWeightChange = delta / priorWeights.average()
        val intakeChange = (lastKcal - priorKcal) / priorKcal
        when {
            abs(relativeWeightChange) >= 0.01 -> WeeklyStatus.LARGE_CHANGE
            diary.goal == MealGoal.LOSS && relativeWeightChange > -0.002 && intakeChange >= -0.05 -> WeeklyStatus.LESS
            diary.goal == MealGoal.GAIN && relativeWeightChange < 0.002 && intakeChange <= 0.05 -> WeeklyStatus.MORE
            diary.goal == MealGoal.MAINTENANCE && relativeWeightChange > 0.004 && intakeChange >= 0.0 -> WeeklyStatus.LESS
            diary.goal == MealGoal.MAINTENANCE && relativeWeightChange < -0.004 && intakeChange <= 0.0 -> WeeklyStatus.MORE
            else -> WeeklyStatus.HOLD
        }
    }
    return WeeklyMealAdjustment(status, last.size, prior.size, delta, lastKcal, priorKcal, protein)
}
