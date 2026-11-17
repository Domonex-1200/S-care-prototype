package com.scare.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.ui.theme.ScareBackground
import com.scare.app.ui.theme.ScareError
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareSurface
import com.scare.app.ui.theme.ScareText
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScareComponentsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun primaryEnabledCallsBackAndHasMinimumTouchHeight() {
        var clicks = 0
        compose.setContent { ScareTheme { ScarePrimaryButton("운동 시작하기", { clicks++ }) } }
        compose.onNodeWithText("운동 시작하기").assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun primaryDisabledBlocksTouch() {
        var clicks = 0
        compose.setContent { ScareTheme { ScarePrimaryButton("시작할 수 없음", { clicks++ }, enabled = false) } }
        compose.onNodeWithText("시작할 수 없음").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, clicks) }
    }

    @Test fun primaryLoadingBlocksRepeatedTouchAndAnnouncesProcessing() {
        var clicks = 0
        compose.setContent { ScareTheme { ScarePrimaryButton("운동 시작하기", { clicks++ }, loading = true) } }
        compose.onNodeWithText("처리 중").assertIsNotEnabled().performTouchInput { click(); click() }
        compose.runOnIdle { assertEquals(0, clicks) }
    }

    @Test fun stepperHoistsRawInputAndBothIncrementCallbacksWithoutStartingAnything() {
        val value = mutableStateOf("10")
        var increments = 0
        var decrements = 0
        compose.setContent { ScareTheme {
            GoalStepper("목표 횟수", value.value, "회", { value.value = it }, { increments++ }, { decrements++ })
        } }
        compose.onNodeWithText("목표 횟수").assertExists()
        compose.onNodeWithText("회").assertExists()
        compose.onNodeWithContentDescription("목표 횟수").assertTextContains("10").performTextReplacement("123")
        compose.onNodeWithContentDescription("목표 횟수").performImeAction()
        compose.onNodeWithContentDescription("목표 횟수 감소").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("목표 횟수 증가").performClick()
        compose.runOnIdle {
            assertEquals("123", value.value)
            assertEquals(1, increments)
            assertEquals(1, decrements)
        }
    }

    @Test fun stepperCallerCanDisableMinusAtOneWithoutAnInternalGoalRule() {
        var decrements = 0
        compose.setContent { ScareTheme {
            GoalStepper("목표 세트", "1", "세트", {}, {}, { decrements++ }, decrementEnabled = false)
        } }
        compose.onNodeWithContentDescription("목표 세트 감소").assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription("목표 세트 증가").assertIsEnabled()
        compose.runOnIdle { assertEquals(0, decrements) }
    }

    @Test fun stepperDisabledBlocksEditingAndBothControls() {
        var calls = 0
        compose.setContent { ScareTheme {
            GoalStepper("목표 횟수", "10", "회", { calls++ }, { calls++ }, { calls++ }, enabled = false)
        } }
        compose.onNodeWithContentDescription("목표 횟수").assertIsNotEnabled()
        compose.onNodeWithContentDescription("목표 횟수 감소").assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithContentDescription("목표 횟수 증가").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, calls) }
    }

    @Test fun stepperShowsCallerErrorWithoutParsingOrClampingEditText() {
        compose.setContent { ScareTheme {
            GoalStepper("목표 횟수", "0", "회", {}, {}, {}, errorText = "1 이상의 정수를 입력해 주세요.")
        } }
        compose.onNodeWithText("1 이상의 정수를 입력해 주세요.").assertIsDisplayed()
        compose.onNodeWithContentDescription("목표 횟수").assertTextContains("0").assertIsEnabled()
        compose.onNodeWithContentDescription("목표 횟수 증가").assertIsNotEnabled()
        compose.onNodeWithContentDescription("목표 횟수 감소").assertIsNotEnabled()
    }

    @Test fun exerciseCardRendersCopyAndOnlyInvokesItsCallback() {
        var clicks = 0
        val enabled = mutableStateOf(true)
        compose.setContent { ScareTheme {
            ExerciseListCard("스쿼트", "하체의 힘과 균형을 기르는 운동", "SQ", { clicks++ }, enabled = enabled.value)
        } }
        compose.onNodeWithText("스쿼트").assertExists()
        compose.onNodeWithText("하체의 힘과 균형을 기르는 운동").assertExists()
        compose.onNodeWithText("SQ").assertExists().performClick()
        compose.runOnIdle { assertEquals(1, clicks); enabled.value = false }
        compose.onNodeWithText("스쿼트").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun metricFeedbackAndStatusRenderCallerCopyWithoutDomainCalculations() {
        compose.setContent { ScareTheme {
            Column {
                WorkoutMetric("30 회", "총 수행")
                FeedbackNote("자세 피드백", "몸통 정렬을 확인해 주세요.", severity = ScareVisualTone.Warning)
                WorkoutStatusChip("측정 중", tone = ScareVisualTone.Measuring)
            }
        } }
        listOf("30 회", "총 수행", "몸통 정렬을 확인해 주세요.", "측정 중").forEach {
            compose.onNodeWithText(it).assertExists()
        }
    }

    @Test fun bottomBarExposesSelectedTabsAndOnlyEnabledCallbacks() {
        var calls = 0
        val selected = mutableStateOf<ScareBottomTab?>(ScareBottomTab.Home)
        compose.setContent { ScareTheme {
            ScareBottomBar(selected.value, { selected.value = it; calls++ },
                enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise), windowInsets = WindowInsets(0, 0, 0, 0))
        } }
        compose.onNodeWithText("홈").assertIsSelected()
        compose.onNodeWithText("운동").assertIsNotSelected().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("운동").assertIsSelected()
        compose.onNodeWithText("AI 코치").assertIsNotEnabled()
        compose.onNodeWithText("기록").assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithText("마이").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, calls); assertEquals(ScareBottomTab.Exercise, selected.value) }
    }

    @Test fun bottomBarIsNonNavigatingByDefault() {
        var calls = 0
        compose.setContent { ScareTheme { ScareBottomBar(null, { calls++ }) } }
        listOf("홈", "운동", "기록", "AI 코치", "마이").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() }
        }
        compose.runOnIdle { assertEquals(0, calls) }
    }

    @Test fun fixedThemeIgnoresSystemDynamicAndLightOverrides() {
        compose.setContent { ScareTheme(darkTheme = false, dynamicColor = true) {
            val scheme = MaterialTheme.colorScheme
            assertEquals(ScarePrimary, scheme.primary)
            assertEquals(ScareBackground, scheme.background)
            assertEquals(ScareSurface, scheme.surface)
            assertEquals(ScareBackground, scheme.onPrimary)
            assertEquals(ScareText, scheme.onSurface)
            assertEquals(ScareText, scheme.onBackground)
            assertEquals(ScareError, scheme.error)
            assertEquals(28f, MaterialTheme.typography.headlineLarge.fontSize.value)
            assertEquals(21f, MaterialTheme.typography.headlineMedium.fontSize.value)
            assertEquals(14f, MaterialTheme.typography.bodyMedium.fontSize.value)
            assertEquals(12f, MaterialTheme.typography.bodySmall.fontSize.value)
        } }
    }

    @Test fun renderFigmaComponentSpecimensForVisualReview() {
        compose.setContent { ScareTheme {
            Surface(Modifier.width(390.dp).testTag("specimens"), color = ScareBackground) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ScarePrimaryButton("운동 시작하기", {}, Modifier.fillMaxWidth())
                    ScarePrimaryButton("시작할 수 없음", {}, Modifier.fillMaxWidth(), enabled = false)
                    ScarePrimaryButton("운동 시작하기", {}, Modifier.fillMaxWidth(), loading = true)
                    ExerciseListCard("스쿼트", "하체의 힘과 균형을 기르는 운동", "SQ", {}, Modifier.fillMaxWidth())
                    GoalStepper("목표 횟수", "10", "회", {}, {}, {}, Modifier.fillMaxWidth())
                }
            }
        } }
        saveScreenshot("components-reference.png")
    }

    @Test fun renderMetricFeedbackAndTabsForVisualReview() {
        compose.setContent { ScareTheme {
            Surface(Modifier.width(390.dp).testTag("specimens"), color = ScareBackground) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    WorkoutMetric("30 회", "총 수행", Modifier.width(108.dp))
                    WorkoutStatusChip("측정 중", tone = ScareVisualTone.Measuring)
                    FeedbackNote("자세 피드백", "운동 분석 결과가 여기에 표시됩니다.", Modifier.fillMaxWidth())
                    ScareBottomBar(ScareBottomTab.Exercise, {}, windowInsets = WindowInsets(0, 0, 0, 0))
                }
            }
        } }
        saveScreenshot("components-feedback-tabs.png")
    }

    @Test fun smallWidthLargeFontKeepsInputAndErrorReachable() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Surface(Modifier.width(240.dp).testTag("specimens"), color = ScareBackground) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ScarePrimaryButton("긴 안내 문구가 있는 운동 시작 버튼", {}, Modifier.fillMaxWidth())
                        GoalStepper("목표 횟수", "0", "회", {}, {}, {}, Modifier.fillMaxWidth(),
                            errorText = "1 이상의 정수를 입력해 주세요.")
                        FeedbackNote("자세 피드백", "몸통 정렬을 확인해 주세요.", Modifier.fillMaxWidth())
                    }
                }
            }
        } }
        compose.onNodeWithText("1 이상의 정수를 입력해 주세요.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("목표 횟수 감소").assertHeightIsAtLeast(48.dp)
        saveScreenshot("components-large-font.png")
    }

    private fun saveScreenshot(name: String) {
        val image = compose.onNodeWithTag("specimens").captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), name).outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
