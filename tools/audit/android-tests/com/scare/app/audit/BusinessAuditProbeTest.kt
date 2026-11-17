package com.scare.app.audit

import com.scare.app.analysis.common.*
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.navigation.*
import com.scare.app.presentation.records.completedRecordSaveUiState
import com.scare.app.session.*
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** These probes deliberately assert current defects so they record reproducible evidence. */
class BusinessAuditProbeTest {
    private val start = Instant.parse("2026-11-16T01:00:00Z")

    @Test fun expiredAccessTokenCannotBeRetriedWhileSessionStillLooksAuthenticated() = runBlocking {
        val session = InMemoryAuthSession().apply { activate(TokenResponse("expired-access", "valid-refresh", "Bearer")) }
        val repository = ExerciseRecordRepository(ExerciseRecordApi(ApiTransport { _, _, _, _, _ ->
            ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""")
        }), session)
        val snapshot = RecordSaveSnapshot.from(WorkoutSaveCandidate("expired-workout",
            RepetitionWorkoutGoal(ExerciseType.SQUAT, 12, 2), 1, emptyList(), 4,
            start, start.plusSeconds(1200), 1200000))
        val result = repository.createRecord(snapshot)
        assertEquals(RecordSaveResult.ConfirmedRejected("AUTH_TOKEN_EXPIRED"), result)
        assertFalse(completedRecordSaveUiState(true, false, result).canRetry)
        assertTrue(session.isAuthenticated.value)
        println("AUDIT expired token: UI still authenticated, save AUTH_REQUIRED, retry disabled")
    }

    @Test fun resendCooldownIsDisplayedAsInvalidResponse() = runBlocking {
        val auth = AuthRepository(AuthApi(AuthApiTransport {
            _, _ -> ApiResponse(429, """{"code":"EMAIL_RESEND_TOO_SOON"}""")
        }))
        assertEquals(AuthResult.Failure(AuthProblem.INVALID_RESPONSE), auth.sendVerificationCode("member@example.test"))
        println("AUDIT resend cooldown mapped to INVALID_RESPONSE instead of wait/retry state")
    }

    @Test fun resultDoneDropsTheOnlyRetrySnapshotBeforeSaveConfirmation() {
        val navigation = ExerciseNavigationViewModel()
        navigation.openExerciseSelection(); navigation.selectExercise(ExerciseType.SQUAT)
        navigation.continueFromDetail(); navigation.editRepetitions("1"); navigation.editSets("1")
        navigation.startRepetitionSession()
        val entry = navigation.sessionEntry!!
        val fixture = SessionTestFixture(1, 1)
        fixture.start(); fixture.emit(1)
        assertTrue(navigation.showResult(entry, fixture.state))
        assertNotNull(navigation.recordSaveSnapshot)
        assertNull(navigation.recordSaveResult)
        assertTrue(navigation.finishResult())
        assertNull(navigation.recordSaveSnapshot)
        println("AUDIT result Done clears unsaved candidate; no retained retry entry")
    }

    @Test fun setupAllowsMoreSetsThanMeasurementApiAccepts() {
        assertTrue(RepetitionGoalDraft("1", "101").isValid)
        assertTrue(PlankSetupDraft("1", "101").isValid)
        println("AUDIT both setup forms accept 101 sets; backend measurement schema caps at 100")
    }

    @Test fun twoFramesSeparatedByThirtySecondsCompleteAPlankSet() {
        val clock = PlankTestClock()
        val config = PlankSessionConfig(PlankWorkoutGoal(30000, 1))
        val runtime = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality), config)
        runtime.onUserEvent(WorkoutUserEvent.START)
        clock.now = 1000
        runtime.onFrame(plankFrame(1000), runtime.captureInput(1000))
        clock.now = 31000; clock.utc = clock.utc.plusSeconds(31)
        runtime.onFrame(plankFrame(31000), runtime.captureInput(31000))
        val outcome = runtime.snapshot().outcome!!
        assertEquals(30000L, outcome.acceptedHoldDurationMs)
        assertEquals(2L, outcome.poseMeasurements.single().measuredFrames)
        println("AUDIT plank completed 30 seconds from 2 frames, with no maximum observation gap")
    }

    @Test fun reversingLungeFacingDirectionChangesTheCountForIdenticalAngles() {
        fun frame(time: Long, leftAngle: Double, leftX: Float, rightX: Float): PoseFrame {
            fun leg(angle: Double, x: Float, names: List<PoseLandmark>): List<PosePoint> {
                val radians = Math.toRadians(angle)
                val hipX = x + (kotlin.math.sin(radians) * .15).toFloat()
                val hipY = .6f + (kotlin.math.cos(radians) * .15).toFloat()
                val positions = listOf(hipX to hipY - .15f, hipX to hipY, x to .6f, x to .82f)
                return names.zip(positions).map { (name, point) -> PosePoint(name, point.first, point.second, 0f, .9f, .9f) }
            }
            val points = leg(leftAngle, leftX, listOf(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP,
                PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)) + leg(170.0, rightX,
                listOf(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE))
            return PoseFrame(time, points.associateBy { it.landmark }, 1000, 1000)
        }
        val frames = listOf(frame(1000, 170.0, .5f, .5f), frame(1100, 120.0, .75f, .4f),
            frame(1200, 90.0, .75f, .4f), frame(1300, 120.0, .75f, .4f), frame(1400, 170.0, .75f, .5f))
        val normal = LungeAnalyzer(PoseQualityThresholds(.5f, .5f))
        val reversed = LungeAnalyzer(PoseQualityThresholds(.5f, .5f))
        var a: Int? = null; var b: Int? = null
        frames.forEach {
            a = normal.analyze(it).repetitionCount
            b = reversed.analyze(it.copy(points = it.points.mapValues { (_, p) -> p.copy(x = 1f - p.x) })).repetitionCount
        }
        assertEquals(1, a)
        assertEquals(0, b)
        println("AUDIT identical lunge joint angles: original facing counts 1, horizontally reversed facing counts 0")
    }
}
