package com.scare.app.ui.exercise

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ExerciseSelectionScreenTest {
    @get:Rule val compose = createComposeRule()
    private val selected = mutableListOf<ExerciseType>()

    private fun show() {
        compose.setContent { ScareTheme {
            ExerciseSelectionScreen({ selected.add(it) }, Modifier.testTag("selection_test_root"))
        } }
    }

    @Test fun headerFourCardsAndPreparationCopyMatchTheApprovedScreen() {
        show()
        listOf("CHOOSE YOUR WORKOUT", "어떤 운동을 할까요?", "운동을 선택하고 자세 분석을 시작하세요",
            "스쿼트", "런지", "푸시업", "플랭크", "SQ", "LU", "PU", "PL",
            "하체 근력과 자세 균형을 위한 운동", "하체 균형과 안정성을 위한 운동",
            "상체 근력 및 몸통 정렬 운동", "코어 근력과 자세 유지 운동").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithText("CHOOSE YOUR WORKOUT").assertIsDisplayed()
        compose.onNodeWithTag("exercise_preparation_note").performScrollTo()
        compose.onNodeWithText("운동 시작 전 준비 화면에서 목표를 설정할 수 있어요.").assertIsDisplayed()
        compose.onNodeWithText("횟수 · 세트 · 카메라 배치").assertIsDisplayed()
        compose.onNodeWithText("9:41").assertDoesNotExist()
        compose.runOnIdle { assertTrue(selected.isEmpty()) }
    }

    @Test fun squatCardEmitsOnlySquat() = verifyMapping(ExerciseType.SQUAT)
    @Test fun lungeCardEmitsOnlyLunge() = verifyMapping(ExerciseType.LUNGE)
    @Test fun pushUpCardEmitsOnlyPushUp() = verifyMapping(ExerciseType.PUSH_UP)
    @Test fun plankCardEmitsOnlyPlank() = verifyMapping(ExerciseType.PLANK)

    private fun verifyMapping(type: ExerciseType) {
        show()
        compose.onNodeWithTag("exercise_card_${type.name}").performScrollTo().assertIsDisplayed()
            .assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(listOf(type), selected) }
    }

    @Test fun bottomBarSelectsExerciseVisuallyAndAllTabsRemainNonNavigating() {
        show()
        compose.onNodeWithText("운동").assertIsSelected()
        listOf("홈", "운동", "기록", "AI 코치", "마이").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() }
        }
        compose.runOnIdle { assertTrue(selected.isEmpty()) }
    }

    @Test fun smallWindowLargeFontKeepsEveryCardReachableAboveTheBottomBar() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ExerciseSelectionScreen({ selected.add(it) },
                    Modifier.width(320.dp).height(500.dp).testTag("selection_test_root"))
            }
        } }
        val barBefore = compose.onNodeWithTag("exercise_selection_bottom_bar").fetchSemanticsNode().boundsInRoot
        saveScreenshot("exercise-selection-large-font-header.png")
        ExerciseType.entries.forEach { type ->
            compose.onNodeWithTag("exercise_card_${type.name}").performScrollTo().assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        }
        compose.onNodeWithTag("exercise_preparation_note").performScrollTo().assertIsDisplayed()
        val note = compose.onNodeWithTag("exercise_preparation_note").fetchSemanticsNode().boundsInRoot
        val barAfter = compose.onNodeWithTag("exercise_selection_bottom_bar").fetchSemanticsNode().boundsInRoot
        assertEquals(barBefore.top, barAfter.top)
        assertTrue(note.bottom <= barAfter.top + 1f)
        compose.onNodeWithText("운동").assertIsDisplayed().assertIsSelected()
        compose.runOnIdle { assertEquals(ExerciseType.entries.toList(), selected) }
        saveScreenshot("exercise-selection-large-font-bottom.png")
    }

    @Test fun normalEmulatorRenderForFigmaComparison() {
        show()
        compose.onNodeWithText("어떤 운동을 할까요?").assertIsDisplayed()
        compose.onNodeWithText("운동").assertIsSelected()
        saveScreenshot("exercise-selection-normal.png")
    }

    private fun saveScreenshot(name: String) {
        val bitmap = compose.onNodeWithTag("selection_test_root").captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
