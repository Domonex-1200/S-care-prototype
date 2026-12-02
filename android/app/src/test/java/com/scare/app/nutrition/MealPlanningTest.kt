package com.scare.app.nutrition

import com.scare.app.data.settings.BodyMeasurement
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class MealPlanningTest {
    private val date = LocalDate.of(2026, 12, 2)
    private val monday = weekStart(date)

    @Test fun `recent meal uses the selected slot and only dates before the log day`() {
        val day = date.toEpochDay()
        val latest = MealEntry("latest", day - 1, MealSlot.BREAKFAST, "두부", 100, 97.0, 9.62)
        val diary = MealDiary(entries = listOf(
            latest.copy(id = "earlier", day = day - 2),
            latest.copy(id = "sameDay", day = day),
            latest.copy(id = "otherSlot", slot = MealSlot.DINNER),
            latest,
        ))
        assertEquals(latest, diary.latestBefore(day, MealSlot.BREAKFAST))
        assertNull(diary.latestBefore(day, MealSlot.LUNCH))
        assertNull(diary.latestBefore(day - 2, MealSlot.BREAKFAST))
    }

    @Test fun `options use excluded ingredients and scale verified measures by consumed grams`() {
        val diary = MealDiary(goal = MealGoal.GAIN, excluded = setOf(MealFood.TOFU))
        val options = mealOptions(diary, date, 0)
        assertEquals(3, options.size)
        assertTrue(options.all { meal -> meal.items.none { it.food == MealFood.TOFU } })
        assertNotEquals(options, mealOptions(diary, date, 0, 3))
        assertTrue(mealOptions(diary.copy(excluded = MealFood.entries.toSet()), date, 0).isEmpty())

        val riceAndTofu = MealOption("두부 현미밥", listOf(MealServing(MealFood.RICE, 150), MealServing(MealFood.TOFU, 80)))
        assertEquals(230, riceAndTofu.grams)
        assertEquals(335.6, riceAndTofu.kcal, 0.0001)
        assertEquals(12.346, riceAndTofu.protein, 0.0001)
        val adjusted = mealOptions(diary, date, 20)
        assertEquals(options.map { it.grams + 20 }, adjusted.map { it.grams })
    }

    @Test fun `incomplete diary days and weight measurements from the current week cannot trigger adjustment`() {
        val diary = diary(MealGoal.LOSS)
        val last = monday.minusDays(2).toEpochDay()
        val adjusted = weeklyMealAdjustment(date, diary.copy(completeDays = diary.completeDays - last),
            weights(75.0, 75.0) + BodyMeasurement(date, 77.0, null, null))
        assertEquals(WeeklyStatus.NOT_ENOUGH_DATA, adjusted.status)
        assertEquals(4, adjusted.recentDays)
        assertEquals(0, adjusted.grams)
        assertEquals(0.0, adjusted.weightDelta!!, 0.0)
        assertEquals(WeeklyStatus.NOT_ENOUGH_DATA, weeklyMealAdjustment(date, diary, weights(75.0, 75.0).take(3)).status)
    }

    @Test fun `weekly choices reflect both goals and intake without compounding changes`() {
        assertEquals(-20, weeklyMealAdjustment(date, diary(MealGoal.LOSS), weights(75.0, 75.0)).grams)
        assertEquals(20, weeklyMealAdjustment(date, diary(MealGoal.GAIN), weights(75.0, 75.0)).grams)
        assertEquals(0, weeklyMealAdjustment(date, diary(MealGoal.MAINTENANCE), weights(75.0, 75.0)).grams)
        assertEquals(-20, weeklyMealAdjustment(date, diary(MealGoal.MAINTENANCE), weights(75.0, 75.4)).grams)
        assertEquals(20, weeklyMealAdjustment(date, diary(MealGoal.MAINTENANCE), weights(75.0, 74.6)).grams)
        assertEquals(0, weeklyMealAdjustment(date, diary(MealGoal.LOSS, recentKcal = 1700.0), weights(75.0, 75.0)).grams)
        assertEquals(0, weeklyMealAdjustment(date, diary(MealGoal.GAIN, recentKcal = 2300.0), weights(75.0, 75.0)).grams)
        assertEquals(WeeklyStatus.LARGE_CHANGE,
            weeklyMealAdjustment(date, diary(MealGoal.LOSS), weights(75.0, 77.0)).status)
        assertEquals(WeeklyStatus.HOLD, weeklyMealAdjustment(date, diary(MealGoal.LOSS), weights(75.0, 74.7)).status)
    }

    @Test fun `editing a logged day requires confirming the changed total again`() {
        val diary = diary(MealGoal.LOSS)
        val original = diary.entries.first()
        val nextDay = original.day + 1
        val edited = diary.save(original.copy(day = nextDay, kcal = 2080.0))
        assertEquals(diary.entries.size, edited.entries.size)
        assertEquals(diary.completeDays - original.day - nextDay, edited.completeDays)
        assertEquals(diary.completeDays - original.day, diary.remove(original).completeDays)
    }

    private fun diary(goal: MealGoal, recentKcal: Double = 2000.0): MealDiary {
        val entries = (2L..6L).flatMap { days ->
            listOf(monday.minusDays(days), monday.minusDays(days + 7)).map { day ->
                MealEntry(day.toString(), day.toEpochDay(), MealSlot.LUNCH, "합계", null,
                    if (day >= monday.minusWeeks(1)) recentKcal else 2000.0, 90.0)
            }
        }
        return MealDiary(goal, entries = entries, completeDays = entries.map { it.day }.toSet())
    }

    private fun weights(earlier: Double, recent: Double) = listOf(
        BodyMeasurement(monday.minusDays(13), earlier, null, null),
        BodyMeasurement(monday.minusDays(11), earlier, null, null),
        BodyMeasurement(monday.minusDays(6), recent, null, null),
        BodyMeasurement(monday.minusDays(3), recent, null, null)
    )
}
