package com.scare.app.ui.exercise

import android.graphics.Bitmap
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.navigation.RepetitionGoalDraft
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExerciseGoalSetupScreenTest {
    @get:Rule val compose = createComposeRule()
    private val draft = mutableStateOf(RepetitionGoalDraft())
    private var starts = 0
    private var backs = 0

    private fun show(small: Boolean = false) {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (small) 2f else density.fontScale)) {
                ExerciseGoalSetupScreen(ExerciseType.SQUAT, draft.value,
                    { draft.value = draft.value.copy(repetitions = it) }, { draft.value = draft.value.copy(sets = it) },
                    { draft.value = draft.value.adjustRepetitions(it) }, { draft.value = draft.value.adjustSets(it) },
                    { backs++ }, { starts++ },
                    (if (small) Modifier.width(320.dp).height(500.dp) else Modifier).testTag("goal_test_root"))
            }
        } }
    }

    @Test fun defaultsSteppersAndExplicitStartMatchTheContract() {
        show()
        compose.onNodeWithContentDescription("목표 횟수").assertTextContains("10")
        compose.onNodeWithContentDescription("목표 세트").assertTextContains("3")
        compose.onNodeWithContentDescription("목표 횟수 증가").performScrollTo().performClick()
        compose.onNodeWithContentDescription("목표 세트 감소").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(RepetitionGoalDraft("11", "2"), draft.value) }
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performImeAction()
        compose.runOnIdle { assertEquals(0, starts) }
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, starts) }
    }

    @Test fun invalidTextRemainsEditableAndBlocksStartAndAdjustments() {
        show()
        listOf("", "0", "-1", "1.5", "abc", "2147483648").forEach { invalid ->
            compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement(invalid)
            compose.runOnIdle { assertEquals(invalid, draft.value.repetitions) }
            compose.onNodeWithContentDescription("목표 횟수 증가").assertIsNotEnabled()
            compose.onNodeWithContentDescription("목표 횟수 감소").assertIsNotEnabled()
            compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement("12")
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("4")
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsEnabled()
        compose.runOnIdle { assertEquals(0, starts) }
    }

    @Test fun invalidSetInputHasItsOwnErrorAndCanBeCorrectedDirectly() {
        show()
        listOf("", "0", "-1", "1.5", "abc", "2147483648").forEach { invalid ->
            compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement(invalid)
            compose.runOnIdle { assertEquals(invalid, draft.value.sets) }
            compose.onNodeWithContentDescription("목표 세트 증가").assertIsNotEnabled()
            compose.onNodeWithContentDescription("목표 세트 감소").assertIsNotEnabled()
            compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("4")
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsEnabled()
        compose.runOnIdle { assertEquals(0, starts) }
    }
    @Test fun maximumAndProductOverflowDoNotWrapOrInventMaximums() {
        show()
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("1")
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement("2147483647")
        compose.onNodeWithContentDescription("목표 횟수 증가").assertIsNotEnabled()
        compose.onNodeWithContentDescription("목표 세트 증가").assertIsNotEnabled()
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsEnabled()
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("2")
        compose.onNodeWithTag("exercise_goal_product_error").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { assertEquals(0, starts) }
    }

    @Test fun oneDisablesOnlyMinusAndDoneNeverStarts() {
        show()
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement("1")
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performImeAction()
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("1")
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performImeAction()
        listOf("목표 횟수", "목표 세트").forEach {
            compose.onNodeWithContentDescription("$it 감소").assertIsNotEnabled()
            compose.onNodeWithContentDescription("$it 증가").assertIsEnabled()
        }
        compose.runOnIdle { assertEquals(0, starts) }
    }

    @Test fun normalGoalRenderForFigmaComparison() {
        show()
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsDisplayed()
        screenshot("exercise-goal-normal.png", "goal_test_root")
    }

    @Test fun smallViewportLargeFontAndKeyboardKeepInputsErrorsAndCtaReachable() {
        show(small = true)
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performClick().performTextReplacement("0")
        compose.onNodeWithText("1 이상의 정수를 입력해 주세요").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement("12")
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performImeAction()
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performClick().performTextReplacement("4")
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsDisplayed().assertIsEnabled()
        screenshot("exercise-goal-large-font.png", "goal_test_root")
        compose.onNodeWithTag("exercise_goal_start").performClick()
        compose.runOnIdle { assertEquals(1, starts) }
    }

    @Test fun detailUsesSquatGuideAndKeepsBackAndContinueAsCallbacks() {
        compose.setContent { ScareTheme {
            ExerciseDetailScreen(ExerciseType.SQUAT, { backs++ }, { starts++ }, Modifier.testTag("detail_test_root"))
        } }
        compose.onNodeWithText("운동 상세").assertIsDisplayed()
        compose.onNodeWithText("발을 어깨너비 정도로 벌리고 서기").assertExists()
        compose.onNodeWithTag("exercise_detail_continue").assertIsDisplayed()
        screenshot("exercise-detail-normal.png", "detail_test_root")
        compose.onNodeWithTag("exercise_page_back").performClick()
        compose.onNodeWithTag("exercise_detail_continue").performClick()
        compose.runOnIdle { assertEquals(1, backs); assertEquals(1, starts) }
    }

    @Test fun detailLargeFontKeepsLastNoticeAndCtaSeparate() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ExerciseDetailScreen(ExerciseType.SQUAT, {}, {},
                    Modifier.width(320.dp).height(500.dp).testTag("detail_test_root"))
            }
        } }
        compose.onNodeWithText("운동 준비 화면에서 휴대폰 위치와 권한을 확인합니다.")
            .performScrollTo().assertIsDisplayed()
        val notice = compose.onNodeWithText("운동 준비 화면에서 휴대폰 위치와 권한을 확인합니다.").fetchSemanticsNode().boundsInRoot
        val cta = compose.onNodeWithTag("exercise_detail_continue").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(notice.bottom <= cta.top)
        screenshot("exercise-detail-large-font.png", "detail_test_root")
    }

    private fun screenshot(name: String, tag: String) {
        val bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
