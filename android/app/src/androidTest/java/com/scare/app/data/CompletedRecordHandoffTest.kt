package com.scare.app.data

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import com.scare.app.ui.exercise.ExerciseResultScreen
import com.scare.app.ui.theme.ScareTheme
import com.scare.app.analysis.common.*
import com.scare.app.analysis.squat.SquatPhase
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.navigation.*
import com.scare.app.presentation.records.CompletedRecordPersistence
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.session.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.net.SocketTimeoutException
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

class CompletedRecordHandoffTest {
    @get:Rule val compose = createComposeRule()
    private val start = Instant.parse("2026-10-21T00:00:00Z")
    private fun navigation(transport: ApiTransport) = ExerciseNavigationViewModel(
        CompletedRecordPersistence(ExerciseRecordRepository(ExerciseRecordApi(transport), AccessTokenProvider { "test-only" })))
    private fun saved(payload: String) = ApiResponse(201,
        """{"recordId":1,"createdAt":"$start",${payload.removePrefix("{")}""")

    private fun show(navigation: ExerciseNavigationViewModel) {
        compose.setContent { ScareTheme {
            navigation.result?.let { result ->
                ExerciseResultScreen(result, onDone = { navigation.finishResult() },
                    saveState = navigation.recordSaveUiState, onRetrySave = navigation::retryCompletedRecordSave)
            }
        } }
    }
    @Test fun completedRepetitionUploadsAfterHandoffWithoutChangingLocalResult() {

        val calls = AtomicInteger()
        val navigation = navigation(ApiTransport { _, _, _, _, payload -> calls.incrementAndGet(); saved(checkNotNull(payload)) })
        show(navigation)
        compose.runOnIdle {
            navigation.openExerciseSelection(); navigation.selectExercise(ExerciseType.SQUAT); navigation.continueFromDetail()
            navigation.editRepetitions("1"); navigation.editSets("1"); navigation.startRepetitionSession()
            val entry = checkNotNull(navigation.sessionEntry)
            val clock = object : SessionClock {
                override fun utcNow() = start
                override fun monotonicNowMs() = 0L
            }
            val controller = WorkoutSessionController(checkNotNull(entry.goal), clock)
            controller.start()
            val segment = checkNotNull(controller.state.measurementSegmentId)
            (1L..2L).forEach { sequence ->
                val time = sequence * 10
                controller.onAnalysis(WorkoutAnalysisResult(segment, sequence,
                    FrameAnalysisResult(ExerciseType.SQUAT, time, PoseTrackingStatus.TRACKING,
                        SquatPhase.TOP, (sequence - 1).toInt(), null, emptyList()),
                    WorkoutTopEvidence(segment, sequence, time, ExerciseType.SQUAT)))
            }
            assertTrue(navigation.showResult(entry, controller.state))
            assertFalse(navigation.showResult(entry, controller.state))
            assertEquals(1, navigation.result?.totalRepetitions)
            assertNull(navigation.sessionEntry)
        }
        compose.waitUntil(10_000) { navigation.recordSaveResult is RecordSaveResult.Saved }
        compose.runOnIdle {
            assertEquals(1, navigation.result?.totalRepetitions)
            assertEquals(ExerciseDestination.RESULT, navigation.destination)
            navigation.retryCompletedRecordSave()
            assertEquals(1, calls.get())
        }
    }
    @Test fun plankLocalResultSurvivesTimeoutAndExplicitRetryKeepsCandidateAndPayload() {

        val calls = AtomicInteger()
        val ids = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val payloads = java.util.Collections.synchronizedList(mutableListOf<String?>())
        val navigation = navigation(ApiTransport { _, _, _, id, payload ->
            ids += id; payloads += payload
            if (calls.incrementAndGet() == 1) throw SocketTimeoutException()
            saved(checkNotNull(payload))
        })
        show(navigation)
        compose.runOnIdle {
            navigation.openExerciseSelection(); navigation.selectExercise(ExerciseType.PLANK); navigation.continueFromDetail()
            navigation.editPlankHold("1"); navigation.editPlankSets("1"); navigation.startPlankSession()
            val entry = checkNotNull(navigation.sessionEntry)
            val config = checkNotNull(entry.plankConfig)
            val outcome = PlankSessionOutcome(config, listOf(1000L), start, start.plusSeconds(3), 3000)
            val state = PlankSessionState(sessionStatus = ExerciseSessionStatus.COMPLETED,
                progress = WorkoutSessionProgress.FINISHED, acceptedHoldDurationMs = 1000,
                config = config, outcome = outcome)
            assertTrue(navigation.showPlankResult(entry, state))
        }
        compose.waitUntil(10_000) { navigation.recordSaveResult is RecordSaveResult.OutcomeUnknown }
        compose.runOnIdle {
            assertEquals(ExerciseResultPerformance.Hold(1000), navigation.result?.performance)
            assertEquals(3000L, navigation.result?.durationMs)
        }
        compose.onNodeWithText("서버 저장 확인 필요").assertExists()
        compose.onNodeWithTag("result_record_save_retry").performScrollTo().performClick()
        compose.waitUntil(10_000) { navigation.recordSaveResult is RecordSaveResult.Saved }
        compose.runOnIdle {
            assertEquals(2, calls.get())
            assertEquals(ids[0], ids[1])
            assertEquals(payloads[0], payloads[1])
            assertEquals(ExerciseResultPerformance.Hold(1000), navigation.result?.performance)
        }
    }
}
