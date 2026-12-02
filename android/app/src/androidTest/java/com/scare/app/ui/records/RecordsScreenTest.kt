package com.scare.app.ui.records

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.R
import com.scare.app.ui.components.ScareBottomBar
import com.scare.app.ui.components.ScareBottomTab
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RecordsScreenTest {
    @get:Rule val compose = createComposeRule()
    private fun screenshot(tag: String, name: String) {
        val bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "records-final")
        directory.mkdirs()
        File(directory, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    @Test fun calendarRendersMetricsMarkersSelectedDateAndHoistedCallbacks() {
        var previous = 0; var next = 0; var recordId = ""; var weekly = 0
        val date = mutableStateOf(RecordsTestFixture.date)
        compose.setContent { ScareTheme {
            RecordsCalendarScreen(RecordsTestFixture.calendar(date.value), { previous++ }, { next++ },
                { date.value = it }, { recordId = it }, { weekly++ }, bottomBar = {
                    ScareBottomBar(ScareBottomTab.Records, {}, enabledTabs = setOf(ScareBottomTab.Home,
                        ScareBottomTab.Exercise, ScareBottomTab.Records, ScareBottomTab.My),
                        windowInsets = WindowInsets(0, 0, 0, 0))
                })
        } }
        compose.onNodeWithText("2026년 10월").assertIsDisplayed()
        listOf("월", "화", "수", "목", "금", "토", "일").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithTag("records_date_2026-10-31").assertIsSelected()
        compose.onNodeWithTag("records_dot_2026-10-06", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("이전 달").performClick()
        compose.onNodeWithContentDescription("다음 달").performClick()
        compose.onNodeWithTag("records_date_2026-10-30").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("선택한 날짜에 운동 기록이 없어요.").assertExists()
        compose.onNodeWithTag("records_date_2026-10-31").performScrollTo().performClick()
        compose.onNodeWithText("12회").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("18세트").assertExists(); compose.onNodeWithText("4종목").assertExists()
        compose.onNodeWithTag("record_card_squat").performScrollTo().assertHasClickAction().performClick()
        compose.onNodeWithTag("records_open_weekly").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, previous); assertEquals(1, next); assertEquals("squat", recordId); assertEquals(1, weekly) }
        compose.onNodeWithText("S-CARE / WORKOUT RECORDS").performScrollTo()
        screenshot("records_calendar", "records-calendar.png")
    }
    @Test fun weeklyUsesRatiosAndAllFiltersWithOneHoistedCallbackPerSelection() {
        val filter = mutableStateOf<ExerciseType?>(null)
        val calls = mutableListOf<ExerciseType?>()
        var previous = 0; var next = 0
        compose.setContent { ScareTheme {
            WeeklyAnalysisScreen(RecordsTestFixture.weekly(filter.value), {}, { previous++ }, { next++ },
                { filter.value = it; calls.add(it) })
        } }
        compose.onNodeWithText("10.26 - 11.01").assertExists()
        compose.onNodeWithContentDescription("이전 주").performClick()
        compose.onNodeWithContentDescription("다음 주").performClick()
        (listOf<ExerciseType?>(null) + ExerciseType.entries).forEach { type ->
            compose.onNodeWithTag("records_filters").performScrollTo().performClick()
            compose.onNodeWithTag("records_filter_${type?.name ?: "ALL"}").performClick().assertDoesNotExist()
        }
        compose.onNodeWithText("5회").assertExists(); compose.onNodeWithText("14세트").assertExists()
        compose.onNodeWithText("100회").assertExists()
        compose.onAllNodes(hasTestTagPrefix("records_ratio_")).assertCountEquals(7)
        compose.onNodeWithContentDescription("정상 82회").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("비정상 18회").assertExists()
        compose.runOnIdle { assertEquals(1, previous); assertEquals(1, next)
            assertEquals(listOf<ExerciseType?>(null) + ExerciseType.entries, calls) }
        compose.runOnIdle { filter.value = null }
        compose.onNodeWithTag("records_back").performScrollTo()
        screenshot("records_weekly", "records-weekly.png")
    }
    @Test fun repetitionDetailDisplaysOnlySuppliedPerformanceSetsAnalysisAndBackCallback() {
        var back = 0
        compose.setContent { ScareTheme { RecordDetailScreen(RecordsTestFixture.squat, { back++ }) } }
        compose.onNodeWithText("30회").assertExists(); compose.onNodeWithText("3세트").assertExists()
        compose.onNodeWithText("12:40").assertExists()
        compose.onNodeWithText("26회").assertExists(); compose.onNodeWithText("4회").assertExists()
        (1..3).forEach { compose.onNodeWithText("SET $it").performScrollTo().assertIsDisplayed() }
        compose.onAllNodesWithText("10 / 10").assertCountEquals(3)
        compose.onNodeWithText("기록 목록으로 돌아가기").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, back) }
        compose.onNodeWithTag("records_back").performScrollTo()
        screenshot("records_detail", "records-detail-repetition.png")
    }
    @Test fun detailExpandsOnlyTheSelectedSetAndShowsSuppliedRepetitionAndCoaching() {
        compose.setContent { ScareTheme { RecordDetailScreen(RecordsTestFixture.squatWithPoseAnalysis, {}) } }

        compose.onNodeWithText("84점").assertExists()
        compose.onNodeWithText("30회").assertExists()
        screenshot("records_detail", "records-example-overview.png")
        compose.onNodeWithTag("records_rep_2_4").assertDoesNotExist()
        compose.onNodeWithTag("records_set_toggle_2").performScrollTo().performClick()
        compose.onNodeWithText("2세트 · 4회").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("무릎 각도 94.0°").performScrollTo().assertIsDisplayed()
        screenshot("records_detail", "records-example-repetition.png")
        compose.onNodeWithTag("records_rep_2_7").performScrollTo().performClick()
        compose.onNodeWithText("깊이가 부족했어요.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("무릎 각도 94.0°").assertDoesNotExist()
        compose.onNodeWithText("AI 종합 분석").performScrollTo().assertIsDisplayed()
        screenshot("records_detail", "records-example-coaching.png")
    }

    @Test fun plankDetailUsesHoldSecondsWithoutRepetitionsOrInventedReadingSettings() {
        compose.setContent { ScareTheme { RecordDetailScreen(RecordsTestFixture.plank, {}) } }
        compose.onNodeWithText("총 유지 시간").assertExists()
        compose.onNodeWithText("90초").assertExists()
        compose.onNodeWithText("총 수행").assertDoesNotExist()
        compose.onNodeWithText("90회").assertDoesNotExist()
        compose.onNodeWithText("운동 당시 판독 설정").assertDoesNotExist()
        compose.onAllNodesWithText("30 / 30초").assertCountEquals(3)
        screenshot("records_detail", "records-detail-plank.png")
    }
    @Composable private fun SmallHost(content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
            Box(Modifier.width(320.dp).height(500.dp)) { content() }
        }
    }
    @Test fun smallCalendarKeepsDatesCardsCtaAndFixedBottomBarReachable() {
        compose.setContent { ScareTheme { SmallHost {
            RecordsRootScreen({}, {}, {}, calendar = RecordsTestFixture.calendar(), weekly = RecordsTestFixture.weekly())
        } } }
        val bar = compose.onNodeWithTag("records_bottom_bar").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithContentDescription("다음 달").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("records_date_2026-10-31").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("record_card_plank").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("records_open_weekly").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val cta = compose.onNodeWithTag("records_open_weekly").fetchSemanticsNode().boundsInRoot
        assertTrue(cta.bottom <= bar.top + 1f)
        assertEquals(bar.top, compose.onNodeWithTag("records_bottom_bar").fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithText("기록").assertIsSelected().assertIsDisplayed()
    }
    @Test fun smallWeeklyFiltersAndBackStayReachable() {
        compose.setContent { ScareTheme { SmallHost { WeeklyAnalysisScreen(RecordsTestFixture.weekly(), {}, {}, {}, {}) } } }
        compose.onNodeWithTag("records_filters").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("records_filter_PLANK").assertIsDisplayed().performClick()
        compose.onNodeWithText("이번 주 코칭").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("records_back").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }
    @Test fun smallDetailAndEmptyCtasRemainReachable() {
        var back = 0
        compose.setContent { ScareTheme { SmallHost { RecordDetailScreen(RecordsTestFixture.plank, { back++ }) } } }
        compose.onNodeWithText("기록 목록으로 돌아가기").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, back) }
    }
    @Test fun smallEmptyKeepsStartCtaAboveFixedBar() {
        compose.setContent { ScareTheme { SmallHost { RecordsRootScreen({}, {}, {}) } } }
        compose.onNodeWithTag("records_start").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val cta = compose.onNodeWithTag("records_start").fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("records_bottom_bar").fetchSemanticsNode().boundsInRoot
        assertTrue(cta.bottom <= bar.top + 1f)
    }
    private fun hasTestTagPrefix(prefix: String) = SemanticsMatcher("test tag starts with $prefix") {
        it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { "" }.startsWith(prefix)
    }
}
