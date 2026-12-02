package com.scare.app.ui.exercise

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.graphics.toPixelMap
import com.scare.app.ui.theme.ScareBackground
import com.scare.app.ui.exercise.live.revealLiveElement
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.squat.SquatExerciseViewModel
import com.scare.app.presentation.exercise.lunge.LungeExerciseViewModel
import com.scare.app.presentation.exercise.pushup.PushUpExerciseViewModel
import com.scare.app.presentation.exercise.plank.PlankExerciseViewModel
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.session.WorkoutSessionProgress
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExerciseNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val navigation = ExerciseNavigationViewModel().also { check(it.openExerciseSelection()) }
    private val created = mutableMapOf<ExerciseType, ViewModel>()
    private val creationCount = mutableMapOf<ExerciseType, Int>()
    private val tick = mutableStateOf(0)
    private val visible = mutableStateOf(true)
    private var input: ((Long) -> PoseInputToken?)? = null
    private var result: ((PoseFrame, PoseInputToken?) -> Unit)? = null

    private fun show() {
        compose.setContent {
            Text("Recomposition ${tick.value}")
            if (visible.value) ExerciseApp(navigation, modifier = Modifier,
                factoryProvider = { entry ->
                    val type = entry.exerciseType
                    val delegate = exerciseViewModelFactory(entry)
                    object : ViewModelProvider.Factory {
                        override fun <T : ViewModel> create(modelClass: Class<T>): T =
                            delegate.create(modelClass).also {
                                created[type] = it
                                creationCount[type] = (creationCount[type] ?: 0) + 1
                            }
                    }
                },
                cameraContent = { _, capture, callback -> input = capture; result = callback })
        }
    }

    @After fun clearOwners() {
        compose.runOnIdle {
            val store = ViewModelStore()
            store.put("navigation", navigation)
            store.clear()
        }
    }

    @Test fun selectionDisplaysFourChoicesAndDoesNotCreateAnExercise() {
        show()
        compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
        ExerciseType.entries.forEach {
            compose.onNodeWithTag("exercise_card_${it.name}").assertIsEnabled()
        }
        compose.runOnIdle {
            assertNull(navigation.sessionEntry)
            assertTrue(created.isEmpty())
            assertNull(input)
            assertNull(result)
        }
    }

    @Test fun unimplementedTabsDoNotCreateDestinationsOrExerciseOwners() {
        show()
        compose.onNodeWithText("운동").assertIsSelected()
        compose.onNodeWithText("홈").assertIsEnabled()
        listOf("기록", "AI 코치").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() }
        }
        compose.runOnIdle {
            assertNull(navigation.sessionEntry)
            assertTrue(created.isEmpty())
            assertNull(input)
            assertNull(result)
        }
    }

    @Test fun detailSetupBackAndInvalidStartNeverCreateExerciseOwners() {
        show()
        compose.onNodeWithTag("exercise_card_SQUAT").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(created.isEmpty()); assertNull(navigation.sessionEntry); assertNull(input); assertNull(result) }
        Espresso.pressBack()
        compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
        compose.onNodeWithTag("exercise_card_SQUAT").performScrollTo().performClick()
        compose.onNodeWithTag("exercise_detail_continue").performClick()
        compose.runOnIdle { assertTrue(created.isEmpty()); assertNull(navigation.sessionEntry); assertNull(input); assertNull(result) }
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement("0")
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().assertIsNotEnabled()
            .performTouchInput { click() }
        compose.runOnIdle { assertTrue(created.isEmpty()); assertNull(navigation.sessionEntry); assertNull(input); assertNull(result) }
        compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performImeAction()
        compose.runOnIdle { assertTrue(created.isEmpty()); assertNull(navigation.sessionEntry) }
        compose.onNodeWithTag("exercise_page_back").performScrollTo().performClick()
        compose.onNodeWithText("운동 상세").assertExists()
        compose.runOnIdle { assertTrue(created.isEmpty()); assertNull(navigation.sessionEntry) }
    }
    @Test fun squatSelectionCreatesOnlySquatAndRoutesItsCameraInput() = verifySelection(ExerciseType.SQUAT, "Squat")
    @Test fun lungeSelectionCreatesOnlyLungeAndRoutesItsCameraInput() = verifySelection(ExerciseType.LUNGE, "Lunge")
    @Test fun pushUpSelectionCreatesOnlyPushUpAndRoutesItsCameraInput() = verifySelection(ExerciseType.PUSH_UP, "Push-up")
    @Test fun plankSelectionCreatesOnlyPlankAndRoutesItsCameraInput() = verifySelection(ExerciseType.PLANK, "Plank")

    @Test fun squatSetupOnlyShowsTheLockedSideDirection() {
        show()
        openSetup(ExerciseType.SQUAT)
        compose.onNodeWithTag("workout_camera_side_only").performScrollTo().assertIsSelected().assertIsNotEnabled()
        compose.onNodeWithTag("squat_camera_auto").assertDoesNotExist()
        compose.onNodeWithTag("squat_camera_front").assertDoesNotExist()
        compose.onNodeWithTag("exercise_goal_start").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(CameraView.SIDE, navigation.sessionEntry?.selectedView) }
        compose.onNodeWithText("선택한 방향 · 측면").assertExists()
    }

    @Test fun otherWorkoutSetupsShowTheSideDirectionAsLocked() {
        show()
        for (type in listOf(ExerciseType.LUNGE, ExerciseType.PUSH_UP, ExerciseType.PLANK)) {
            openSetup(type)
            compose.onNodeWithTag("workout_camera_side_only").performScrollTo().assertIsSelected().assertIsNotEnabled()
            compose.onNodeWithTag("squat_camera_front").assertDoesNotExist()
            compose.runOnIdle { check(navigation.backBeforeSession()); check(navigation.backBeforeSession()) }
        }
    }

    private fun verifySelection(type: ExerciseType, label: String) {
        show()
        startFromSelection(type)
        compose.onNodeWithText(when (type) {
            ExerciseType.SQUAT -> "스쿼트"; ExerciseType.LUNGE -> "런지"
            ExerciseType.PUSH_UP -> "푸시업"; ExerciseType.PLANK -> "플랭크"
        }).assertExists()
        compose.onNodeWithTag("live_action_START").assertDoesNotExist()
        var selected: ViewModel? = null
        var startedAt: java.time.Instant? = null
        var segment: Long? = null
        compose.runOnIdle {
            assertEquals(setOf(type), created.keys)
            selected = created[type]
            assertEquals(WorkoutSessionProgress.PREPARING, progress(checkNotNull(selected)))
            startedAt = startedAt(checkNotNull(selected))
            segment = segment(checkNotNull(selected))
            assertNotNull(startedAt)
            assertEquals(1L, segment)
            if (type != ExerciseType.PLANK) {
                assertEquals(com.scare.app.session.RepetitionWorkoutGoal(type, 12, 4), goal(checkNotNull(selected)))
            } else assertNull(navigation.sessionEntry?.goal)
            tick.value++
        }
        compose.runOnIdle {
            assertEquals(1, creationCount[type])
            assertSame(selected, created[type])
            assertEquals(startedAt, startedAt(checkNotNull(selected)))
            assertEquals(segment, segment(checkNotNull(selected)))
        }
        compose.runOnIdle {
            val token = checkNotNull(input?.invoke(1000))
            checkNotNull(result).invoke(PoseFrame(1000, emptyMap(), 1000, 1000), token)
            assertEquals(PoseTrackingStatus.NO_POSE, tracking(checkNotNull(selected)))
            assertEquals(WorkoutSessionProgress.PREPARING, progress(checkNotNull(selected)))
            assertEquals(setOf(type), created.keys)
            assertFalse(navigation.selectExercise(ExerciseType.entries.first { it != type }))
        }
        compose.onNodeWithText("운동 선택으로").assertDoesNotExist()
    }

    @Test fun retainedSessionOwnerDoesNotConfigureOrStartAgainAfterCompositionRecreation() {
        show()
        startFromSelection(ExerciseType.SQUAT)
        var original: SquatExerciseViewModel? = null
        var started: java.time.Instant? = null
        var measurementSegment: Long? = null
        compose.runOnIdle {
            original = created[ExerciseType.SQUAT] as SquatExerciseViewModel
            started = original!!.uiState.session?.startedAt
            measurementSegment = original!!.uiState.session?.measurementSegmentId
            original!!.onUserEvent(WorkoutUserEvent.PAUSE)
            visible.value = false
        }
        compose.waitForIdle()
        compose.runOnIdle { visible.value = true }
        compose.runOnIdle {
            assertEquals(1, creationCount[ExerciseType.SQUAT])
            assertSame(original, created[ExerciseType.SQUAT])
            assertEquals(WorkoutSessionProgress.PAUSED, original!!.uiState.session?.progress)
            assertEquals(started, original!!.uiState.session?.startedAt)
            assertNull(original!!.uiState.session?.measurementSegmentId)
            assertEquals(1L, measurementSegment)
        }
    }
    @Test fun discardReturnAndReselectionCreateANewSessionInsteadOfReusingOldRuntime() {
        show()
        startFromSelection(ExerciseType.SQUAT)
        var old: ViewModel? = null
        compose.runOnIdle { old = created[ExerciseType.SQUAT] }
        discardCurrentSession()
        compose.onNodeWithText("운동 선택으로").performClick()
        compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
        compose.runOnIdle { assertNull((old as SquatExerciseViewModel).onUserEvent(WorkoutUserEvent.START)) }
        startFromSelection(ExerciseType.SQUAT)
        compose.runOnIdle {
            assertNotSame(old, created[ExerciseType.SQUAT])
            assertEquals(2, creationCount[ExerciseType.SQUAT])
        }
    }

    @Test fun activeBackUsesExistingConfirmationAndDiscardBeforeReturningToSelection() {
        show()
        startFromSelection(ExerciseType.SQUAT)
        Espresso.pressBack()
        compose.runOnIdle {
            assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, progress(checkNotNull(created[ExerciseType.SQUAT])))
            assertNotNull(navigation.sessionEntry)
        }
        Espresso.pressBack()
        compose.runOnIdle {
            assertEquals(WorkoutSessionProgress.PREPARING, progress(checkNotNull(created[ExerciseType.SQUAT])))
        }
        compose.onNodeWithTag("live_action_REQUEST_EXIT").revealLiveElement().performClick()
        compose.onNodeWithTag("live_action_REQUEST_DISCARD").revealLiveElement().performClick()
        compose.onNodeWithTag("live_action_CONFIRM_DISCARD").revealLiveElement().performClick()
        val boundary = compose.onNodeWithTag("session_boundary").captureToImage().toPixelMap()
        assertEquals(ScareBackground, boundary[2, 2])
        val footer = compose.onNodeWithTag("session_return")
        val buttonBounds = footer.getUnclippedBoundsInRoot()
        val screenBounds = compose.onNodeWithTag("session_boundary").getUnclippedBoundsInRoot()
        assertTrue(buttonBounds.top.value > (screenBounds.top.value + screenBounds.bottom.value) / 2f)
        assertEquals((screenBounds.left.value + screenBounds.right.value) / 2f,
            (buttonBounds.left.value + buttonBounds.right.value) / 2f, 1f)
        footer.assertIsEnabled().performClick()
        compose.onNodeWithText("어떤 운동을 할까요?").assertExists()
        startFromSelection(ExerciseType.LUNGE)
        compose.onNodeWithTag("live_action_START").assertDoesNotExist()
    }

    @Test fun oldCameraCallbackCannotUpdateTheNextSelectedExercise() {
        show()
        startFromSelection(ExerciseType.PLANK)
        var oldToken: PoseInputToken? = null
        var oldCallback: ((PoseFrame, PoseInputToken?) -> Unit)? = null
        compose.runOnIdle {
            oldToken = input?.invoke(1000)
            oldCallback = result
            val vm = created.getValue(ExerciseType.PLANK) as PlankExerciseViewModel
            vm.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
            vm.onUserEvent(WorkoutUserEvent.REQUEST_DISCARD)
            vm.onUserEvent(WorkoutUserEvent.CONFIRM_DISCARD)
        }
        compose.onNodeWithText("운동 선택으로").performClick()
        startFromSelection(ExerciseType.PUSH_UP)
        compose.runOnIdle {
            val vm = created.getValue(ExerciseType.PUSH_UP) as PushUpExerciseViewModel
            val before = vm.uiState
            checkNotNull(oldCallback).invoke(PoseFrame(1000, emptyMap(), 1000, 1000), checkNotNull(oldToken))
            assertEquals(before, vm.uiState)
        }
    }

    private fun openSetup(type: ExerciseType) {
        compose.onNodeWithTag("exercise_card_${type.name}").performScrollTo().performClick()
        compose.onNodeWithTag("exercise_detail_continue").assertIsEnabled().performClick()
    }

    private fun startFromSelection(type: ExerciseType) {
        openSetup(type)
        if (type != ExerciseType.PLANK) {
            compose.onNodeWithContentDescription("목표 횟수").performScrollTo().performTextReplacement("12")
            compose.onNodeWithContentDescription("목표 세트").performScrollTo().performTextReplacement("4")
            compose.onNodeWithContentDescription("목표 세트").performScrollTo().performImeAction()
            compose.onNodeWithTag("exercise_goal_start").performScrollTo().performClick()
        } else {
            compose.onNodeWithTag("plank_setup_start").performScrollTo().performClick()
        }
    }

    private fun discardCurrentSession() {
        compose.onNodeWithTag("live_action_REQUEST_EXIT").revealLiveElement().performClick()
        compose.onNodeWithTag("live_action_REQUEST_DISCARD").revealLiveElement().performClick()
        compose.onNodeWithTag("live_action_CONFIRM_DISCARD").revealLiveElement().performClick()
    }
    private fun startedAt(vm: ViewModel) = when (vm) {
        is SquatExerciseViewModel -> vm.uiState.session?.startedAt
        is LungeExerciseViewModel -> vm.uiState.session?.startedAt
        is PushUpExerciseViewModel -> vm.uiState.session?.startedAt
        is PlankExerciseViewModel -> vm.uiState.session?.startedAt
        else -> error("Unexpected ViewModel")
    }

    private fun segment(vm: ViewModel) = when (vm) {
        is SquatExerciseViewModel -> vm.uiState.session?.measurementSegmentId
        is LungeExerciseViewModel -> vm.uiState.session?.measurementSegmentId
        is PushUpExerciseViewModel -> vm.uiState.session?.measurementSegmentId
        is PlankExerciseViewModel -> vm.uiState.session?.measurementSegmentId
        else -> error("Unexpected ViewModel")
    }

    private fun goal(vm: ViewModel) = when (vm) {
        is SquatExerciseViewModel -> vm.uiState.session?.goal
        is LungeExerciseViewModel -> vm.uiState.session?.goal
        is PushUpExerciseViewModel -> vm.uiState.session?.goal
        else -> null
    }
    private fun progress(vm: ViewModel) = when (vm) {
        is SquatExerciseViewModel -> vm.uiState.session?.progress
        is LungeExerciseViewModel -> vm.uiState.session?.progress
        is PushUpExerciseViewModel -> vm.uiState.session?.progress
        is PlankExerciseViewModel -> vm.uiState.session?.progress
        else -> error("Unexpected ViewModel")
    }

    private fun tracking(vm: ViewModel) = when (vm) {
        is SquatExerciseViewModel -> vm.uiState.trackingStatus
        is LungeExerciseViewModel -> vm.uiState.trackingStatus
        is PushUpExerciseViewModel -> vm.uiState.trackingStatus
        is PlankExerciseViewModel -> vm.uiState.trackingStatus
        else -> error("Unexpected ViewModel")
    }
}
