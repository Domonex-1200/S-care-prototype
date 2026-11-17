package com.scare.app.ui.exercise.plank

import com.scare.app.ui.exercise.live.revealLiveElement
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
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
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import com.scare.app.presentation.exercise.plank.PlankExerciseViewModel
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.navigation.*
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.ui.ScareApp
import com.scare.app.ui.exercise.exerciseViewModelFactory
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PlankSetupTest {
    @get:Rule val compose = createComposeRule()
    private val navigation = ExerciseNavigationViewModel()
    private val app = AppNavigationViewModel()
    private var owners = 0
    private var mounts = 0
    private var disposals = 0
    private var vm: PlankExerciseViewModel? = null
    private fun show() = compose.setContent { ScareTheme {
        Box(Modifier.fillMaxSize().testTag("plank_app")) {
        ScareApp(app, navigation, Modifier, factoryProvider = { entry ->
            val delegate = exerciseViewModelFactory(entry)
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T = delegate.create(modelClass).also {
                    owners++; vm = it as PlankExerciseViewModel
                }
            }
        }, cameraContent = { _, _, _ ->
            DisposableEffect(Unit) { mounts++; onDispose { disposals++ } }
        })
        }
    } }
    @After fun cleanup() { compose.runOnIdle {
        ViewModelStore().also { it.put("navigation", navigation); it.put("app", app); it.clear() }
    } }
    private fun enterSetup() {
        compose.onNodeWithText("운동").performClick()
        compose.onNodeWithTag("exercise_card_PLANK").performScrollTo().performClick()
        compose.onNodeWithTag("exercise_detail_continue").performClick()
    }
    private fun noResources() = compose.runOnIdle {
        assertEquals(0, owners); assertEquals(0, mounts); assertNull(navigation.sessionEntry)
    }
    private fun screenshot(tag: String, name: String) {
        val image = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "plank-setup-final")
        directory.mkdirs()
        File(directory, name).outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    @Test fun defaultSetupAndUnavailablePresetsCustomBackAndInvalidStartAllocateNothing() {
        show(); enterSetup(); noResources()
        compose.onNodeWithText("기본").assertIsSelected().assertIsEnabled()
        listOf("쉬움", "엄격").forEach { compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() } }
        compose.onNodeWithContentDescription("목표 유지 시간").assertTextContains("30")
        compose.onNodeWithContentDescription("목표 세트").assertTextContains("3")
        compose.runOnIdle {
            assertFalse(app.openRecords(navigation)); assertFalse(navigation.openHome())
            assertEquals(PlankThresholds.INITIAL, navigation.plankSetupDraft.configOrNull()?.thresholds)
        }
        compose.onNodeWithContentDescription("목표 유지 시간").performScrollTo().performTextReplacement("45")
        compose.onNodeWithContentDescription("목표 유지 시간").performImeAction()
        compose.onNodeWithTag("plank_open_custom").performScrollTo().performClick()
        compose.onNodeWithTag("plank_custom_apply").performScrollTo().assertIsNotEnabled()
        noResources()
        compose.onNodeWithText("고급 판독 기준").performScrollTo()
        screenshot("plank_custom", "plank-custom-criteria.png")
        Espresso.pressBack()
        compose.onNodeWithContentDescription("목표 유지 시간").performScrollTo().assertTextContains("45")
        compose.onNodeWithText("기본").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("목표 유지 시간").performScrollTo().performTextReplacement("0")
        compose.onNodeWithContentDescription("목표 유지 시간").performImeAction()
        compose.onNodeWithTag("plank_setup_start").performScrollTo().assertIsNotEnabled()
        noResources()
        Espresso.pressBack()
        compose.runOnIdle { assertEquals(ExerciseDestination.DETAIL, navigation.destination) }
        Espresso.pressBack()
        compose.runOnIdle { assertEquals(ExerciseDestination.SELECTION, navigation.destination) }
        noResources()
    }
    @Test fun realFactoryAcceptsGoalRestRequiresManualBaselineAndFinalResultDisposesCameraAndOwner() {
        show(); enterSetup()
        compose.onNodeWithContentDescription("목표 유지 시간").performScrollTo().performTextReplacement("1")
        compose.onNodeWithContentDescription("목표 유지 시간").performImeAction()
        compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("2")
        compose.onNodeWithContentDescription("목표 세트").performImeAction()
        compose.onNodeWithTag("plank_setup_start").performScrollTo().performClick()
        var delayed: com.scare.app.pose.PoseInputToken? = null
        compose.runOnIdle {
            val active = checkNotNull(vm)
            assertEquals(1, owners); assertEquals(1, mounts)
            assertEquals(PlankThresholds.INITIAL, active.uiState.session?.config?.thresholds)
            assertFalse(app.openRecords(navigation))
            feed(active, 1000)
            val completing = active.capturePoseInput(2000)
            delayed = active.capturePoseInput(3000)
            active.onSourcedPoseFrame(frame(2000), completing)
            assertEquals(WorkoutSessionProgress.RESTING, active.uiState.session?.progress)
            assertEquals(1000L, active.uiState.holdDurationMs)
            assertNull(active.capturePoseInput(3500))
        }
        compose.onNodeWithTag("live_action_START_NEXT_SET").revealLiveElement().assertIsEnabled()
        compose.runOnIdle { assertEquals(1, mounts); assertEquals(1, disposals) }
        screenshot("plank_app", "plank-rest.png")
        compose.onNodeWithTag("live_action_START_NEXT_SET").performClick()
        compose.runOnIdle {
            val active = checkNotNull(vm)
            assertEquals(WorkoutSessionProgress.PREPARING, active.uiState.session?.progress)
            assertEquals(2, mounts); assertEquals(1, disposals)
            assertEquals(2, active.uiState.session?.currentSetNumber)
            assertEquals(0L, active.uiState.session?.currentSetHoldDurationMs)
            active.onSourcedPoseFrame(frame(3000), delayed)
            assertEquals(WorkoutSessionProgress.PREPARING, active.uiState.session?.progress)
            feed(active, 4000)
            assertEquals(0L, active.uiState.session?.currentSetHoldDurationMs)
            feed(active, 5000)
        }
        compose.onNodeWithTag("exercise_result").assertExists()
        compose.onNodeWithTag("result_hold_duration").performScrollTo().assertExists()
        compose.onNodeWithText("2초").assertExists()
        compose.onNodeWithTag("result_repetitions").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(ExerciseDestination.RESULT, navigation.destination)
            assertNull(navigation.sessionEntry)
            assertEquals(2, mounts); assertEquals(mounts, disposals)
            assertEquals(ExerciseResultPerformance.Hold(2000), navigation.result?.performance)
            val before = navigation.result
            vm?.onSourcedPoseFrame(frame(3000), delayed)
            assertNull(vm?.onUserEvent(WorkoutUserEvent.START))
            assertEquals(before, navigation.result)
        }
        screenshot("exercise_result", "plank-result.png")
    }
    @Test fun setupSmallViewportDoubleFontKeepsFieldsPresetsCustomAndStartReachable() {
        val draft = mutableStateOf(PlankSetupDraft())
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                PlankSetupScreen(draft.value, { draft.value = draft.value.copy(holdSeconds = it) },
                    { draft.value = draft.value.copy(sets = it) }, { draft.value = draft.value.adjustHold(it) },
                    { draft.value = draft.value.adjustSets(it) }, {}, {}, {},
                    Modifier.width(320.dp).height(500.dp).testTag("plank_setup_small"))
            }
        } }
        listOf("목표 유지 시간", "목표 세트").forEach {
            compose.onNodeWithContentDescription(it).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
        compose.onNodeWithText("기본").performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("plank_open_custom").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("plank_setup_start").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        screenshot("plank_setup_small", "plank-setup-large-font.png")
    }
    @Test fun customSmallViewportDoubleFontKeepsPreviewAndDisabledApplyReachable() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                PlankCustomCriteriaScreen({}, Modifier.width(320.dp).height(500.dp))
            }
        } }
        listOf("허리 높이 허용 범위", "몸통 정렬 허용 범위", "어깨 정렬 허용 범위", "자세 오류 재알림 민감도").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("plank_custom_apply").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
    }
    @Test fun normalSetupUsesFigmaDefaultsAndHasNoRootTabs() {
        show(); enterSetup()
        compose.onNodeWithTag("plank_setup_start").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("운동 준비").performScrollTo()
        screenshot("plank_setup", "plank-setup.png")
        compose.onNodeWithText("기록").assertDoesNotExist()
        noResources()
    }
    private fun feed(active: PlankExerciseViewModel, time: Long) = active.onSourcedPoseFrame(frame(time), active.capturePoseInput(time))
    private fun frame(time: Long): PoseFrame {
        val coordinates = listOf(
            Triple(PoseLandmark.LEFT_SHOULDER, 0.3f, 0.4f), Triple(PoseLandmark.LEFT_ELBOW, 0.3f, 0.5f),
            Triple(PoseLandmark.LEFT_WRIST, 0.4f, 0.5f), Triple(PoseLandmark.LEFT_HIP, 0.5f, 0.4f),
            Triple(PoseLandmark.LEFT_KNEE, 0.65f, 0.4f), Triple(PoseLandmark.LEFT_ANKLE, 0.8f, 0.4f))
        return PoseFrame(time, coordinates.associate { (name, x, y) -> name to PosePoint(name, x, y, 0f, 0.9f, 0.9f) }, 1000, 1000)
    }
}