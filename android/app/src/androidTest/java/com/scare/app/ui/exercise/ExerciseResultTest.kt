package com.scare.app.ui.exercise

import android.graphics.Bitmap
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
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
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.analysis.pushup.PushUpAnalyzer
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.squat.SquatExerciseViewModel
import com.scare.app.presentation.exercise.lunge.LungeExerciseViewModel
import com.scare.app.presentation.exercise.pushup.PushUpExerciseViewModel
import com.scare.app.presentation.exercise.plank.PlankExerciseViewModel
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.navigation.*
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutSessionState
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import java.time.Instant
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExerciseResultTest {
    @get:Rule val compose = createComposeRule()
    private val navigation = ExerciseNavigationViewModel()
    private var now = 0L
    private val clock = object : SessionClock {
        override fun utcNow(): Instant = Instant.EPOCH.plusMillis(now)
        override fun monotonicNowMs() = now
    }
    private val quality = PoseQualityThresholds(0.5f, 0.5f)
    private val created = mutableListOf<ViewModel>()
    private var input: ((Long) -> PoseInputToken?)? = null
    private var callback: ((PoseFrame, PoseInputToken?) -> Unit)? = null
    private var cameraMounts = 0
    private var cameraDisposals = 0
    private var timestamp = 0L
    private val tick = mutableStateOf(0)

    private fun show() {
        compose.setContent { ScareTheme {
            Text("", Modifier.testTag("tick_" + tick.value))
            ExerciseApp(navigation, Modifier, factoryProvider = { entry ->
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        val vm = when (entry.exerciseType) {
                            ExerciseType.SQUAT -> SquatExerciseViewModel(SquatAnalyzer(quality)).also {
                                it.configureSession(checkNotNull(entry.goal), clock, quality); it.onUserEvent(WorkoutUserEvent.START) }
                            ExerciseType.LUNGE -> LungeExerciseViewModel(LungeAnalyzer(quality)).also {
                                it.configureSession(checkNotNull(entry.goal), clock, quality); it.onUserEvent(WorkoutUserEvent.START) }
                            ExerciseType.PUSH_UP -> PushUpExerciseViewModel(PushUpAnalyzer(quality)).also {
                                it.configureSession(checkNotNull(entry.goal), clock, quality); it.onUserEvent(WorkoutUserEvent.START) }
                            ExerciseType.PLANK -> PlankExerciseViewModel().also {
                                it.configureSession(clock, quality, config = checkNotNull(entry.plankConfig)); it.onUserEvent(WorkoutUserEvent.START) }
                        }
                        created.add(vm)
                        return vm as T
                    }
                }
            }, cameraContent = { _, capture, result ->
                input = capture; callback = result
                DisposableEffect(Unit) { cameraMounts++; onDispose { cameraDisposals++ } }
            })
        } }
    }

    private fun enter(type: ExerciseType) {
        if (navigation.destination == ExerciseDestination.HOME) {
            compose.onNodeWithTag("home_start_exercise").performScrollTo().performClick()
        }
        compose.onNodeWithTag("exercise_card_" + type.name).performScrollTo().performClick()
        compose.onNodeWithTag("exercise_detail_continue").performClick()
        if (type != ExerciseType.PLANK) {
            compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement("2")
            compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("1")
            compose.onNodeWithContentDescription("목표 세트").performImeAction()
            compose.onNodeWithTag("exercise_goal_start").performScrollTo().performClick()
        } else {
            compose.onNodeWithTag("plank_setup_start").performScrollTo().performClick()
        }
        compose.waitForIdle()
    }
    private fun state(vm: ViewModel): WorkoutSessionState = checkNotNull(when(vm) {
        is SquatExerciseViewModel -> vm.uiState.session
        is LungeExerciseViewModel -> vm.uiState.session
        is PushUpExerciseViewModel -> vm.uiState.session
        else -> error("Repetition only")
    })

    private fun event(vm: ViewModel, event: WorkoutUserEvent): Any? = when (vm) {
        is SquatExerciseViewModel -> vm.onUserEvent(event)
        is LungeExerciseViewModel -> vm.onUserEvent(event)
        is PushUpExerciseViewModel -> vm.onUserEvent(event)
        is PlankExerciseViewModel -> vm.onUserEvent(event)
        else -> error("Unexpected owner")
    }

    private fun finish(type: ExerciseType) {
        compose.runOnIdle {
            fun feed(angle: Double) {
                timestamp += 100
                val frame = when(type) {
                    ExerciseType.SQUAT -> ResultPoseFixture.knees(timestamp, angle)
                    ExerciseType.LUNGE -> ResultPoseFixture.knees(timestamp, angle, 170.0, 0.75f, 0.4f)
                    ExerciseType.PUSH_UP -> ResultPoseFixture.pushUp(timestamp, angle)
                    ExerciseType.PLANK -> error("No normal completion policy")
                }
                checkNotNull(callback).invoke(frame, checkNotNull(input).invoke(timestamp))
            }
            feed(170.0)
            now += 65000
            repeat(2) { listOf(120.0, 90.0, 120.0, 170.0).forEach(::feed) }
        }
        compose.waitForIdle()
    }

    @After fun clear() {
        compose.runOnIdle { ViewModelStore().also { it.put("navigation", navigation); it.clear() } }
    }
    @Test fun openingJointAnglesShowsARecordedRepetitionWithoutExtraSelections() {
        show()
        enter(ExerciseType.SQUAT)
        finish(ExerciseType.SQUAT)

        compose.onNodeWithText("관절 각도 보기").performScrollTo().performClick()
        compose.onNodeWithText("관측 최저점").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("무릎 각도 90.0°").performScrollTo().assertIsDisplayed()
    }

    @Test fun allThreeActualAnalyzerPathsHandoffFinalValuesAndDisposeCameraAndOwnerOnce() {
        show()
        var delayed: (() -> Unit)? = null
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEachIndexed { index, type ->
            enter(type)
            val vm = created.last()
            compose.runOnIdle { val before = state(vm); delayed?.invoke(); assertEquals(before, state(vm)) }
            val entry = checkNotNull(navigation.sessionEntry)
            val oldCallback = checkNotNull(callback)
            val oldInput = checkNotNull(input)
            var oldToken: PoseInputToken? = null
            compose.runOnIdle { oldToken = oldInput(timestamp + 1) }
            finish(type)
            compose.runOnIdle { assertEquals(ExerciseDestination.RESULT, navigation.destination) }
            compose.onNodeWithTag("exercise_result").assertExists()
            compose.onNodeWithText("2 회").assertExists()
            compose.onNodeWithText("1 세트").assertExists()
            compose.onNodeWithText("01:05").assertExists()
            compose.onNodeWithTag("live_camera").assertDoesNotExist()
            delayed = { oldCallback(PoseFrame(checkNotNull(oldToken).timestampMs, emptyMap(), 1000, 1000), oldToken) }
            val snapshot = checkNotNull(navigation.result)
            compose.runOnIdle {
                assertEquals(ExerciseDestination.RESULT, navigation.destination)
                assertEquals(type, snapshot.exerciseType)
                assertEquals(state(vm).outcome?.durationMs, snapshot.durationMs)
                assertNull(navigation.sessionEntry)
                assertNull(event(vm, WorkoutUserEvent.START))
                assertNull(oldInput(timestamp + 1000))
                val before = state(vm)
                oldCallback(PoseFrame(checkNotNull(oldToken).timestampMs, emptyMap(), 1000, 1000), oldToken)
                assertEquals(before, state(vm))
                assertFalse(navigation.showResult(entry, before))
                assertEquals(index + 1, cameraDisposals)
                now += 100000
                tick.value++
            }
            compose.onNodeWithText("01:05").assertExists()
            compose.runOnIdle { assertSame(snapshot, navigation.result); assertEquals(index + 1, cameraDisposals) }
            screenshot("result-" + type.name.lowercase() + ".png")
            compose.onNodeWithTag("exercise_result_done").performClick()
            compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
            compose.runOnIdle { assertNull(navigation.result) }
        }
        enter(ExerciseType.PLANK)
        compose.runOnIdle {
            val plank = created.last() as PlankExerciseViewModel
            val before = plank.uiState
            delayed?.invoke()
            assertEquals(before, plank.uiState)
            assertEquals(4, created.size)
            assertEquals(4, cameraMounts)
            assertNull(navigation.result)
            assertNull(navigation.sessionEntry?.goal)
        }
        compose.onNodeWithTag("exercise_result").assertDoesNotExist()
    }

    @Test fun resultSystemBackReturnsToSelectionAndReselectionHasANewOwner() {
        show(); enter(ExerciseType.SQUAT)
        val old = navigation.sessionEntry
        finish(ExerciseType.SQUAT)
        Espresso.pressBack()
        compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
        compose.runOnIdle { assertNull(navigation.result); assertNull(navigation.sessionEntry) }
        enter(ExerciseType.SQUAT)
        compose.runOnIdle {
            assertNotSame(old, navigation.sessionEntry)
            assertEquals(2, created.size)
        }
        compose.onNodeWithTag("exercise_result").assertDoesNotExist()
    }

    @Test fun discardIncludingPlankDoesNotBecomeSuccessfulResult() {
        show()
        listOf(ExerciseType.SQUAT, ExerciseType.PLANK).forEach { type ->
            enter(type)
            compose.runOnIdle {
                val vm = created.last()
                event(vm, WorkoutUserEvent.REQUEST_EXIT)
                event(vm, WorkoutUserEvent.REQUEST_DISCARD)
                event(vm, WorkoutUserEvent.CONFIRM_DISCARD)
            }
            compose.onNodeWithTag("exercise_result").assertDoesNotExist()
            compose.onNodeWithText("운동 선택으로").performClick()
            compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
        }
    }

    @Test fun smallViewportLargeFontKeepsFinalMetricsAndCompletionReachableWithoutUnsupportedFeatures() {
        var done = 0
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ExerciseResultScreen(ExerciseResultSnapshot(ExerciseType.LUNGE, 17, 2, 125000), { done++ },
                    Modifier.width(320.dp).height(500.dp))
            }
        } }
        compose.onNodeWithText("17 회").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2 세트").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("02:05").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("자세 점수").assertDoesNotExist()
        compose.onNodeWithText("자세 분석 피드백").assertDoesNotExist()
        compose.onNodeWithText("운동 기록 확인하기").assertDoesNotExist()
        compose.onNodeWithTag("exercise_result_done").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, done) }
        screenshot("result-large-font.png")
    }

    private fun screenshot(name: String) {
        val bitmap = compose.onNodeWithTag("exercise_result").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}