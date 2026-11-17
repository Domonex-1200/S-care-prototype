package com.scare.app.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.navigation.ExerciseDestination
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.ui.exercise.ExerciseApp
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HomeScreenTest {
    @get:Rule val compose = createComposeRule()
    private val navigation = ExerciseNavigationViewModel()
    private var exerciseOwners = 0
    private var cameras = 0

    private fun showApp() {
        compose.setContent { ScareTheme {
            ExerciseApp(navigation, Modifier.testTag("home_test_root"), factoryProvider = {
                exerciseOwners++
                object : ViewModelProvider.Factory {
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = error("No session may be created")
                }
            }, cameraContent = { _, _, _ -> cameras++ })
        } }
    }

    @After fun cleanup() {
        compose.runOnIdle { ViewModelStore().also { it.put("navigation", navigation); it.clear() } }
    }

    private fun assertNoExerciseResources() {
        compose.runOnIdle {
            assertEquals(0, exerciseOwners); assertEquals(0, cameras)
            assertNull(navigation.sessionEntry); assertNull(navigation.result)
        }
    }

    @Test fun initialHomeUsesApprovedStaticCopyAndRealTabSemanticsWithoutUserOrRecordClaims() {
        showApp()
        compose.onNodeWithText(InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.home_eyebrow)).assertIsDisplayed()
        compose.onNodeWithText("오늘도 움직일 시간!").assertIsDisplayed()
        compose.onNodeWithText("홈").assertIsSelected().assertIsEnabled()
        compose.onNodeWithText("운동").assertIsNotSelected().assertIsEnabled()
        compose.onNodeWithText("AI 코치").assertIsNotEnabled()
        compose.onNodeWithText("기록").assertIsNotEnabled()
        compose.onNodeWithText("마이").assertIsEnabled().assertIsNotSelected()
        compose.onNodeWithText("9:41").assertDoesNotExist()
        compose.onNodeWithTag("home_recent_empty").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("운동 기록 조회 준비 중").assertExists()
        compose.onNodeWithText("현재는 최근 운동 기록을 불러올 수 없어요.").assertExists()
        assertNoExerciseResources()
        compose.onNodeWithText(InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.home_eyebrow)).performScrollTo()
        screenshot("home-normal.png")
    }

    @Test fun heroAndRootTabsRoundTripWithoutSessionOrCameraAndSelectionBackReturnsHome() {
        showApp()
        compose.onNodeWithTag("home_start_exercise").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        repeat(3) {
            compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
            compose.onNodeWithText("운동").assertIsSelected().assertIsEnabled()
            compose.onNodeWithText("홈").assertIsNotSelected().assertIsEnabled().performClick()
            compose.onNodeWithText("오늘도 움직일 시간!").assertExists()
            compose.onNodeWithText("홈").assertIsSelected()
            assertNoExerciseResources()
            compose.onNodeWithText("운동").performClick()
        }
        assertNoExerciseResources()
        Espresso.pressBack()
        compose.onNodeWithText("오늘도 움직일 시간!").assertExists()
        assertNoExerciseResources()
    }

    @Test fun recordsRemainDisabledOnBothImplementedRoots() {
        showApp()
        repeat(2) { index ->
            val destination = if (index == 0) ExerciseDestination.HOME else ExerciseDestination.SELECTION
            listOf("기록", "AI 코치").forEach {
                compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() }
                compose.runOnIdle { assertEquals(destination, navigation.destination) }
            }
            assertNoExerciseResources()
            if (index == 0) compose.onNodeWithText("운동").performClick()
        }
    }

    @Test fun everyQuickCardOpensItsGuideWithoutStartingAnyExercise() {
        showApp()
        ExerciseType.entries.forEach { type ->
            compose.onNodeWithTag("home_exercise_" + type.name).performScrollTo()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
            compose.onNodeWithText("운동 상세").assertExists()
            compose.runOnIdle {
                assertEquals(ExerciseDestination.DETAIL, navigation.destination)
                assertEquals(type, navigation.selectedExerciseType)
            }
            assertNoExerciseResources()
            Espresso.pressBack()
            compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
            compose.onNodeWithText("홈").performClick()
        }
        assertNoExerciseResources()
    }

    @Test fun smallViewportAndLargeFontKeepAllShortcutsRecentNoticeHeroAndTabsReachable() {
        var opened = 0
        val selected = mutableListOf<ExerciseType>()
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                HomeScreen({ opened++ }, { selected.add(it) },
                    Modifier.width(320.dp).height(500.dp).testTag("home_test_root"))
            }
        } }
        val bar = compose.onNodeWithTag("home_bottom_bar").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("home_start_exercise").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).performClick()
        ExerciseType.entries.forEach { type ->
            compose.onNodeWithTag("home_exercise_" + type.name).performScrollTo().assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).performClick()
        }
        compose.onNodeWithTag("home_recent_empty").performScrollTo().assertIsDisplayed()
        val notice = compose.onNodeWithTag("home_recent_empty").fetchSemanticsNode().boundsInRoot
        val after = compose.onNodeWithTag("home_bottom_bar").fetchSemanticsNode().boundsInRoot
        assertEquals(bar.top, after.top)
        assertTrue(notice.bottom <= after.top + 1f)
        compose.onNodeWithText("홈").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("운동").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(2, opened); assertEquals(ExerciseType.entries.toList(), selected)
        }
        screenshot("home-large-font.png")
    }

    private fun screenshot(name: String) {
        val bitmap = compose.onNodeWithTag("home_test_root").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}