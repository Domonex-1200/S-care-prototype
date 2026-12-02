package com.scare.app.ui.exercise.live

import com.scare.app.ui.exercise.live.revealLiveElement
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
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
import com.scare.app.R
import com.scare.app.analysis.common.*
import com.scare.app.presentation.exercise.plank.PlankExerciseUiState
import com.scare.app.presentation.exercise.plank.PlankSessionState
import com.scare.app.presentation.exercise.squat.SquatExerciseUiState
import com.scare.app.presentation.exercise.lunge.LungeExerciseUiState
import com.scare.app.presentation.exercise.pushup.PushUpExerciseUiState
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.WorkoutDiagnostics
import com.scare.app.session.*
import com.scare.app.ui.exercise.squat.SquatExerciseScreen
import com.scare.app.ui.exercise.lunge.LungeExerciseScreen
import com.scare.app.ui.exercise.pushup.PushUpExerciseScreen
import com.scare.app.ui.exercise.plank.PlankExerciseScreen
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExerciseLiveContentTest {
    @get:Rule val compose = createComposeRule()
    private val clock = object : SessionClock {
        override fun utcNow() = Instant.EPOCH
        override fun monotonicNowMs() = 0L
    }
    private fun state() = WorkoutSessionController(RepetitionWorkoutGoal(ExerciseType.SQUAT, 10, 3), clock).state
    private fun feedback(severity: FeedbackSeverity = FeedbackSeverity.ERROR) = PostureFeedback(
        object : FeedbackCode { override val value = "squat_too_shallow" }, severity, null)
    private val session = mutableStateOf(state())
    private val tracking = mutableStateOf<PoseTrackingStatus?>(PoseTrackingStatus.TRACKING)
    private val notes = mutableStateOf(listOf(feedback()))
    private val clicks = mutableListOf<WorkoutUserEvent>()
    private fun show(small: Boolean = false) {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (small) 2f else density.fontScale)) {
                SquatExerciseScreen(SquatExerciseUiState(trackingStatus = tracking.value, repetitionCount = 999,
                    feedback = notes.value, session = session.value), { clicks.add(it) },
                    (if (small) Modifier.width(320.dp).height(500.dp) else Modifier).testTag("live_test_root"),
                    cameraContent = { Box(it.testTag("camera_callback_content")) })
            }
        } }
    }

    @Test fun everyProgressExposesOnlyItsExistingActionsAndBlocksUnsupportedSave() {
        show()
        val events = mapOf(
            WorkoutSessionProgress.READY to listOf(WorkoutUserEvent.START),
            WorkoutSessionProgress.PREPARING to listOf(WorkoutUserEvent.PAUSE, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.MEASURING to listOf(WorkoutUserEvent.PAUSE, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.PAUSED to listOf(WorkoutUserEvent.RESUME, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.RESTING to listOf(WorkoutUserEvent.START_NEXT_SET, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.EXIT_CONFIRMING to listOf(WorkoutUserEvent.CONTINUE_WORKOUT, WorkoutUserEvent.REQUEST_DISCARD),
            WorkoutSessionProgress.DISCARD_CONFIRMING to listOf(WorkoutUserEvent.CANCEL_DISCARD, WorkoutUserEvent.CONFIRM_DISCARD),
            WorkoutSessionProgress.SAVE_PENDING to emptyList(),
            WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE to listOf(WorkoutUserEvent.RETURN_TO_WORKOUT),
            WorkoutSessionProgress.CONTRACT_VIOLATION to emptyList(),
            WorkoutSessionProgress.FINISHED to emptyList())
        val statuses = mapOf(
            WorkoutSessionProgress.READY to R.string.live_ready,
            WorkoutSessionProgress.PREPARING to R.string.live_preparing,
            WorkoutSessionProgress.MEASURING to R.string.live_v2_correction,
            WorkoutSessionProgress.PAUSED to R.string.live_paused,
            WorkoutSessionProgress.RESTING to R.string.live_v2_rest,
            WorkoutSessionProgress.EXIT_CONFIRMING to R.string.live_exit,
            WorkoutSessionProgress.DISCARD_CONFIRMING to R.string.live_discard_confirm,
            WorkoutSessionProgress.SAVE_PENDING to R.string.live_saving,
            WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE to R.string.live_save_failed,
            WorkoutSessionProgress.CONTRACT_VIOLATION to R.string.live_conflict,
            WorkoutSessionProgress.FINISHED to R.string.live_finished)
        events.forEach { (progress, allowed) ->
            compose.runOnIdle {
                session.value = state().copy(progress = progress,
                    saveAttempt = if (progress == WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE)
                        WorkoutSaveAttempt("c", "r", WorkoutSaveStatus.NOT_SAVED_CONFIRMED) else null)
                clicks.clear()
            }
            val statusText = InstrumentationRegistry.getInstrumentation().targetContext.getString(statuses.getValue(progress))
            compose.onNodeWithTag("live_status").assert(hasText(statusText) or hasAnyDescendant(hasText(statusText)))
            WorkoutUserEvent.entries.forEach { event ->
                val node = compose.onNodeWithTag("live_action_${event.name}")
                when {
                    event in allowed -> node.revealLiveElement().assertIsEnabled().performClick()
                    progress == WorkoutSessionProgress.EXIT_CONFIRMING && event == WorkoutUserEvent.SAVE_AND_EXIT ->
                        node.revealLiveElement().assertIsNotEnabled().performTouchInput { click() }
                    progress == WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE && event == WorkoutUserEvent.RETRY_SAVE ->
                        node.revealLiveElement().assertIsNotEnabled().performTouchInput { click() }
                    else -> node.assertDoesNotExist()
                }
            }
            compose.runOnIdle { assertEquals(allowed.toSet(), clicks.toSet()); assertEquals(allowed.size, clicks.size) }
        }
    }

    @Test fun liveDiagnosticsShowsLocalSnapshotAtLargeFontSize() {
        val report = WorkoutDiagnostics(ExerciseType.SQUAT, null)
            .snapshot(WorkoutSessionProgress.MEASURING, CameraView.SIDE, repetitions = 4)
        compose.setContent {
            ScareTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, 2f),
                    LocalWorkoutDiagnostics provides { report }
                ) {
                    SquatExerciseScreen(
                        SquatExerciseUiState(session = state().copy(progress = WorkoutSessionProgress.MEASURING)),
                        onEvent = {}, modifier = Modifier.width(320.dp), cameraContent = { Box(it) }
                    )
                }
            }
        }
        compose.onNodeWithTag("measurement_diagnostics").revealLiveElement().performClick()
        compose.onNodeWithTag("measurement_diagnostics_report").assertTextContains("인정 횟수 4회", substring = true)
        compose.onNodeWithTag("measurement_manual_attempts").performScrollTo().performTextInput("6")
        compose.onNodeWithTag("measurement_attempt_comparison").assertTextContains("차이 2회", substring = true)
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithTag("measurement_diagnostics_report").assertDoesNotExist()
    }

    @Test fun preparingAndPausedMaskFeedbackEvenWhenTrackingAndRawCountRemainStale() {
        session.value = state().copy(progress = WorkoutSessionProgress.MEASURING, currentSetRepetitions = 4)
        show()
        compose.onNodeWithText("조금 더 깊이 앉아 주세요.").revealLiveElement().assertIsDisplayed()
        compose.onNodeWithText("교정 필요").assertExists()
        listOf(WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.PAUSED, WorkoutSessionProgress.RESTING).forEach { progress ->
            compose.runOnIdle { session.value = session.value.copy(progress = progress) }
            compose.onNodeWithText("조금 더 깊이 앉아 주세요.").assertDoesNotExist()
            compose.onNodeWithTag("live_current_analysis").assertDoesNotExist()
        }
    }

    @Test fun measuringFeedbackRequiresTrackingAndEmptyFeedbackIsNotAGoodVerdict() {
        session.value = state().copy(progress = WorkoutSessionProgress.MEASURING)
        show()
        compose.onNodeWithText("조금 더 깊이 앉아 주세요.").assertExists()
        listOf(PoseTrackingStatus.NO_POSE, PoseTrackingStatus.LOW_CONFIDENCE, null).forEach { status ->
            compose.runOnIdle { tracking.value = status }
            compose.onNodeWithText("조금 더 깊이 앉아 주세요.").assertDoesNotExist()
            compose.onNodeWithTag("live_current_analysis").assertDoesNotExist()
        }
        compose.runOnIdle { tracking.value = PoseTrackingStatus.TRACKING; notes.value = emptyList() }
        compose.onAllNodesWithText("분석 중").onFirst().assertExists()
        compose.onNodeWithText("정상 자세").assertDoesNotExist()
        compose.onNodeWithText("완벽해요").assertDoesNotExist()
    }

    @Test fun confirmedSaveFailureUsesCandidateTimeAndUnknownBlocksReturn() {
        val candidate = WorkoutSaveCandidate("c", state().goal, 1, emptyList(), 4, Instant.EPOCH, Instant.EPOCH, 65000)
        session.value = state().copy(progress = WorkoutSessionProgress.SAVE_PENDING, durationMs = 999000,
            saveCandidate = candidate, saveAttempt = WorkoutSaveAttempt("c", "r", WorkoutSaveStatus.OUTCOME_UNKNOWN))
        show()
        compose.onNodeWithText("01:05").revealLiveElement().assertIsDisplayed()
        compose.onNodeWithText("16:39").assertDoesNotExist()
        compose.onNodeWithText("저장할 기록 시간").assertExists()
        compose.onNodeWithTag("live_action_RETURN_TO_WORKOUT").assertDoesNotExist()
        compose.runOnIdle {
            session.value = session.value.copy(progress = WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE,
                saveAttempt = session.value.saveAttempt?.copy(status = WorkoutSaveStatus.NOT_SAVED_CONFIRMED))
        }
        compose.onNodeWithTag("live_action_RETURN_TO_WORKOUT").revealLiveElement().performClick()
        compose.runOnIdle { assertEquals(listOf(WorkoutUserEvent.RETURN_TO_WORKOUT), clicks) }
    }

    @Test fun lateConflictOverridesFinishedAndHidesAllControlsAndFrameFeedback() {
        val outcome = WorkoutSessionOutcome(WorkoutEndReason.GOAL_COMPLETED, state().goal, 3, listOf(10,10,10), 0,
            Instant.EPOCH, Instant.EPOCH, 125000)
        session.value = state().copy(progress = WorkoutSessionProgress.FINISHED, outcome = outcome,
            saveConflict = WorkoutSaveConflict("c", "r", WorkoutSaveStatus.SAVED, WorkoutSaveStatus.NOT_SAVED_CONFIRMED))
        show()
        compose.onAllNodesWithText("저장 응답이 일치하지 않아요").onFirst().assertExists()
        compose.onNodeWithText("02:05").revealLiveElement().assertIsDisplayed()
        compose.onNodeWithText("전체 운동 완료").assertDoesNotExist()
        compose.onNodeWithText("조금 더 깊이 앉아 주세요.").assertDoesNotExist()
        WorkoutUserEvent.entries.forEach { compose.onNodeWithTag("live_action_${it.name}").assertDoesNotExist() }
    }

    @Test fun allExerciseScreensKeepCameraSlotAndUseSessionAcceptedValues() {
        val type = mutableStateOf(ExerciseType.SQUAT)
        val source = state().copy(progress = WorkoutSessionProgress.MEASURING, currentSetRepetitions = 4)
        compose.setContent { ScareTheme {
            val camera: @androidx.compose.runtime.Composable (Modifier) -> Unit = { Box(it.testTag("camera_callback_content")) }
            when (type.value) {
                ExerciseType.SQUAT -> SquatExerciseScreen(SquatExerciseUiState(repetitionCount = 999, session = source), {}, cameraContent = camera)
                ExerciseType.LUNGE -> LungeExerciseScreen(LungeExerciseUiState(repetitionCount = 999, session = source), {}, cameraContent = camera)
                ExerciseType.PUSH_UP -> PushUpExerciseScreen(PushUpExerciseUiState(repetitionCount = 999, session = source), {}, cameraContent = camera)
                ExerciseType.PLANK -> PlankExerciseScreen(PlankExerciseUiState(holdDurationMs = 999999,
                    session = PlankSessionState(progress = WorkoutSessionProgress.PAUSED, acceptedHoldDurationMs = 12500)), {}, cameraContent = camera)
            }
        } }
        ExerciseType.entries.forEach { exercise ->
            compose.runOnIdle { type.value = exercise }


            if (exercise == ExerciseType.PLANK) {
                compose.onNodeWithTag("live_state_panel").assertExists()
                compose.onNodeWithTag("camera_callback_content").assertDoesNotExist()
                compose.onNodeWithText("12.5 초").revealLiveElement().assertIsDisplayed()
                compose.onNodeWithText("목표 횟수").assertDoesNotExist()
                compose.onNodeWithText("현재 세트").assertDoesNotExist()
                compose.onNodeWithTag("live_action_START_NEXT_SET").assertDoesNotExist()
            } else {
                compose.onNodeWithTag("live_camera").assertExists()
                compose.onNodeWithTag("camera_callback_content").assertExists()
                compose.onAllNodesWithText("4 회").onFirst().revealLiveElement().assertIsDisplayed()
                compose.onNodeWithText("999 회").assertDoesNotExist()
            }
        }
    }

    @Test fun smallWindowLargeFontKeepsRestMetricsAndManualNextSetReachable() {
        session.value = state().copy(progress = WorkoutSessionProgress.RESTING,
            currentSetRepetitions = 0, completedSetRepetitions = listOf(10), durationMs = 65000)
        show(small = true)
        compose.onNodeWithText("완료 횟수").revealLiveElement().assertIsDisplayed()
        compose.onNodeWithText("1 / 3").revealLiveElement().assertIsDisplayed()
        compose.onNodeWithTag("live_action_START_NEXT_SET").revealLiveElement().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        screenshot("live-rest-large-font.png")
        compose.onNodeWithTag("live_action_START_NEXT_SET").performClick()
        compose.runOnIdle { assertEquals(listOf(WorkoutUserEvent.START_NEXT_SET), clicks) }
    }

    @Test fun preparingLeavesCenteredCameraPermissionUiAccessible() {
        var permissions = 0
        compose.setContent { ScareTheme {
            SquatExerciseScreen(SquatExerciseUiState(session = state().copy(progress = WorkoutSessionProgress.PREPARING)), {},
                cameraContent = { modifier ->
                    Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
                        androidx.compose.material3.Button({ permissions++ }, Modifier.testTag("camera_permission_control")) {
                            androidx.compose.material3.Text("카메라 권한 허용")
                        }
                    }
                })
        } }
        compose.onNodeWithTag("camera_permission_control").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, permissions) }
        // Preparation copy lives outside the camera; it cannot cover the permission view.
        val camera = compose.onNodeWithTag("live_camera").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("live_session_notice").revealLiveElement()
        val notice = compose.onNodeWithTag("live_session_notice").fetchSemanticsNode().boundsInRoot
        val currentCamera = compose.onNodeWithTag("live_camera").fetchSemanticsNode().boundsInRoot
        assertTrue(notice.top >= currentCamera.bottom)
        assertTrue(camera.height > 0)
    }
    @Test fun normalLiveRenderUsesRealValuesAndCameraSlotWithoutFakePoseAssets() {
        session.value = state().copy(progress = WorkoutSessionProgress.MEASURING, currentSetRepetitions = 4, durationMs = 125000)
        notes.value = emptyList()
        show()
        compose.onNodeWithTag("live_camera").assertIsDisplayed()
        compose.onAllNodesWithText("4 회").onFirst().revealLiveElement().assertIsDisplayed()
        screenshot("live-squat-content.png")
    }

    private fun screenshot(name: String) {
        val bitmap = compose.onNodeWithTag("live_test_root").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
