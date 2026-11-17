package com.scare.app.ui.auth

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.*
import com.scare.app.analysis.squat.SquatPhase
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.pushup.PushUpPhase
import com.scare.app.data.remote.*
import com.scare.app.data.repository.RecordSaveResult
import com.scare.app.presentation.auth.*
import com.scare.app.presentation.navigation.*
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.session.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

class AuthenticatedRecordHandoffTest {
    @get:Rule val compose = createComposeRule()
    @Test fun authenticatedFactoryUploadsAllNormalOutcomesAndPreservesLocalResults() {
        val start = Instant.parse("2026-10-21T00:00:00Z")
        val calls = AtomicInteger()
        val owner = AppIntegrationViewModel("https://example.test",
            AuthApiTransport { _, _ -> ApiResponse(200,
                """{"accessToken":"handoff-test-T","refreshToken":"handoff-test-R","tokenType":"Bearer"}""") },
            ApiTransport { _, _, token, _, payload ->
                assertEquals("handoff-test-T", token)
                calls.incrementAndGet()
                ApiResponse(201, """{"recordId":1,"createdAt":"""" + start + "\"," + checkNotNull(payload).removePrefix("{"))
            })
        val store = ViewModelStore()
        val auth = ViewModelProvider(store, owner.authFactory)[AuthViewModel::class.java]
        compose.setContent { Text("Integration boundary") }
        compose.runOnIdle { auth.login("a@b.c", "x") }
        compose.waitUntil(5000) { owner.session.isAuthenticated.value }
        ExerciseType.entries.forEach { type ->
            val navigation = ViewModelProvider(store, owner.exerciseFactory)[type.name, ExerciseNavigationViewModel::class.java]
            compose.runOnIdle {
                navigation.openExerciseSelection(); navigation.selectExercise(type); navigation.continueFromDetail()
                if (type == ExerciseType.PLANK) {
                    navigation.editPlankHold("1"); navigation.editPlankSets("1"); navigation.startPlankSession()
                    val entry = checkNotNull(navigation.sessionEntry)
                    val config = checkNotNull(entry.plankConfig)
                    val outcome = PlankSessionOutcome(config, listOf(1000L), start, start.plusSeconds(2), 2000)
                    assertTrue(navigation.showPlankResult(entry, PlankSessionState(
                        sessionStatus = ExerciseSessionStatus.COMPLETED, progress = WorkoutSessionProgress.FINISHED,
                        config = config, outcome = outcome, acceptedHoldDurationMs = 1000)))
                } else {
                    navigation.editRepetitions("1"); navigation.editSets("1"); navigation.startRepetitionSession()
                    val entry = checkNotNull(navigation.sessionEntry)
                    val controller = WorkoutSessionController(checkNotNull(entry.goal), object : SessionClock {
                        override fun utcNow() = start
                        override fun monotonicNowMs() = 0L
                    })
                    controller.start()
                    val segment = checkNotNull(controller.state.measurementSegmentId)
                    val phase = when(type) {
                        ExerciseType.SQUAT -> SquatPhase.TOP
                        ExerciseType.LUNGE -> LungePhase.TOP
                        else -> PushUpPhase.TOP
                    }
                    (1L..2L).forEach { sequence ->
                        controller.onAnalysis(WorkoutAnalysisResult(segment, sequence,
                            FrameAnalysisResult(type, sequence * 10, PoseTrackingStatus.TRACKING,
                                phase, (sequence - 1).toInt(), null, emptyList()),
                            WorkoutTopEvidence(segment, sequence, sequence * 10, type)))
                    }
                    assertTrue(navigation.showResult(entry, controller.state))
                }
                assertNotNull(navigation.result)
                assertNull(navigation.sessionEntry)
            }
            compose.waitUntil(5000) { navigation.recordSaveResult is RecordSaveResult.Saved }
            compose.runOnIdle {
                assertNotNull(navigation.result)
                assertEquals(ExerciseDestination.RESULT, navigation.destination)
            }
        }
        compose.runOnIdle { assertEquals(4, calls.get()); store.clear() }
    }
}
