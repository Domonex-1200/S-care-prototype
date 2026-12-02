package com.scare.app.audit

import com.scare.app.analysis.common.*
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.pose.*
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.navigation.*
import com.scare.app.presentation.records.CompletedRecordPersistence
import com.scare.app.session.*
import java.time.Instant
import java.nio.file.Files
import java.util.Base64
import java.io.IOException
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BusinessRegressionTest {
    private val start = Instant.parse("2026-11-16T01:00:00Z")
    private fun snapshot() = RecordSaveSnapshot.from(WorkoutSaveCandidate("recover:workout",
        RepetitionWorkoutGoal(ExerciseType.SQUAT, 12, 2), 1, emptyList(), 4,
        start, start.plusSeconds(1200), 1200000))
    private fun jwt(id: Int, nonce: Int): String = "e30." + Base64.getUrlEncoder().withoutPadding().encodeToString(
        """{"userId":$id,"email":"user$id@example.test","nonce":$nonce}""".toByteArray()) + ".signature"
    private fun tokens(id: Int, nonce: Int) = TokenResponse(jwt(id, nonce), "refresh-$nonce", "Bearer")
    private fun reply(id: Int, nonce: Int) = ApiResponse(200, """{"accessToken":"${jwt(id, nonce)}","refreshToken":"refresh-$nonce","tokenType":"Bearer"}""")

    @Test fun unfinishedSaveCannotBeDismissedAndSameCandidateCanBeRecovered() = runBlocking {
        var online = false
        val api = ExerciseRecordApi(ApiTransport { _, _, _, candidate, body ->
            assertEquals(snapshot().candidateId, candidate)
            if (!online) throw IOException("offline")
            val json = com.google.gson.JsonParser.parseString(body).asJsonObject
            json.addProperty("recordId", 17); json.addProperty("createdAt", start.toString())
            ApiResponse(201, json.toString())
        })
        val repository = ExerciseRecordRepository(api, AccessTokenProvider { "access" })
        val navigation = ExerciseNavigationViewModel(CompletedRecordPersistence(repository), this)
        navigation.accountChanged("owner-one")
        navigation.restorePending(snapshot())
        assertFalse(navigation.finishResult())
        withTimeout(5000) { while (navigation.isRecordSaveInFlight) delay(1) }
        assertTrue(navigation.recordSaveResult is RecordSaveResult.OutcomeUnknown)
        assertFalse(navigation.finishResult()); assertNotNull(navigation.recordSaveSnapshot)
        online = true; navigation.retryCompletedRecordSave()
        withTimeout(5000) { while (navigation.isRecordSaveInFlight) delay(1) }
        assertTrue(navigation.recordSaveResult is RecordSaveResult.Saved)
        assertTrue(navigation.finishResult())
    }

    @Test fun simultaneousExpiredRequestsRotateOnlyOnce() {
        val session = InMemoryAuthSession().apply { activate(tokens(1, 1)) }
        val refreshes = java.util.concurrent.atomic.AtomicInteger()
        val initialRequests = java.util.concurrent.CountDownLatch(2)
        session.configureRefresh(AuthApi(AuthApiTransport { _, _ -> refreshes.incrementAndGet(); reply(1, 2) }))
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val requests = (1..2).map {
                executor.submit<Int> {
                    session.authenticatedRequest(jwt(1, 1)) { token ->
                        if (token == jwt(1, 1)) {
                            initialRequests.countDown()
                            check(initialRequests.await(5, java.util.concurrent.TimeUnit.SECONDS))
                            ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""")
                        } else ApiResponse(200, "ok")
                    }.status
                }
            }
            assertEquals(listOf(200, 200), requests.map { it.get(10, java.util.concurrent.TimeUnit.SECONDS) })
            assertEquals(1, refreshes.get())
        } finally { executor.shutdownNow() }
    }

    @Test fun passwordChangeCanFinishAfterSameAccountTokenRotation() = runBlocking {
        val session = InMemoryAuthSession().apply { activate(tokens(1, 1)) }
        val captured = session.logoutContext()!!
        session.configureRefresh(AuthApi(AuthApiTransport { _, _ -> reply(1, 2) }))
        val api = UserApi(object : UserApiTransport {
            override fun getMe(token: String) = error("unused")
            override fun changePassword(token: String, body: String) = session.authenticatedRequest(token) {
                if (it == jwt(1, 1)) ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") else ApiResponse(204, "")
            }
        })
        assertEquals(PasswordChangeResult.CHANGED, PasswordChangeRepository(api, session).change("old", "new"))
        assertFalse(session.isCurrent(captured))
        assertTrue(session.isAccountContextCurrent(captured))
        assertTrue(session.clearAccountIfCurrent(captured)); assertFalse(session.isAuthenticated.value)
    }

    @Test fun withdrawalResponseIsKeptAcrossSameAccountRotation() = runBlocking {
        val session = InMemoryAuthSession().apply { activate(tokens(1, 1)) }
        session.configureRefresh(AuthApi(AuthApiTransport { _, _ -> reply(1, 2) }))
        val api = UserApi(object : UserApiTransport {
            override fun getMe(token: String) = error("unused")
            override fun withdraw(token: String) = session.authenticatedRequest(token) {
                if (it == jwt(1, 1)) ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") else ApiResponse(204, "")
            }
        })
        assertEquals(AccountWithdrawalResult.WITHDRAWN, AccountWithdrawalRepository(api, session).withdraw())
    }

    @Test fun expiredTokenRefreshReplaysOnceAndKeepsAccountRevision() {
        val session = InMemoryAuthSession().apply { activate(tokens(1, 1)) }
        val revision = session.authContextRevision.value
        val scope = session.accountScope()
        var refreshes = 0
        session.configureRefresh(AuthApi(AuthApiTransport { path, _ ->
            assertEquals("/api/v1/auth/reissue", path); refreshes++; reply(1, 2)
        }))
        var requests = 0
        val result = session.authenticatedRequest(jwt(1, 1)) { token ->
            requests++
            if (token == jwt(1, 1)) ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") else ApiResponse(200, "ok")
        }
        assertEquals(200, result.status); assertEquals(2, requests); assertEquals(1, refreshes)
        assertEquals(scope, session.accountScope()); assertEquals(revision, session.authContextRevision.value)
    }

    @Test fun rejectedRefreshEndsAuthenticationWithoutReplaying() {
        val session = InMemoryAuthSession().apply { activate(tokens(1, 1)) }
        session.configureRefresh(AuthApi(AuthApiTransport { _, _ -> ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") }))
        var requests = 0
        session.authenticatedRequest(jwt(1, 1)) { requests++; ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") }
        assertEquals(1, requests); assertFalse(session.isAuthenticated.value)
    }

    @Test fun newLoginDuringRefreshCannotReceiveOldResponseOrReplay() {
        val session = InMemoryAuthSession().apply { activate(tokens(1, 1)) }
        session.configureRefresh(AuthApi(AuthApiTransport { _, _ -> session.activate(tokens(2, 1)); reply(1, 2) }))
        var requests = 0
        session.authenticatedRequest(jwt(1, 1)) { requests++; ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") }
        assertEquals(1, requests); assertEquals(jwt(2, 1), session.accessToken())
    }

    @Test fun durablePendingSurvivesRepositoryRestartAndOnlySameAccountCanReadIt() = runBlocking {
        val directory = Files.createTempDirectory("scare-pending-test").toFile()
        try {
            val session = InMemoryAuthSession().apply { activate(tokens(1, 1)) }
            val api = ExerciseRecordApi(ApiTransport { _, _, _, _, _ -> throw IOException("offline") })
            val first = ExerciseRecordRepository(api, session, PendingRecordStore(directory))
            assertTrue(first.createRecord(snapshot()) is RecordSaveResult.OutcomeUnknown)
            session.activate(tokens(1, 2))
            assertTrue(first.createRecord(snapshot()) is RecordSaveResult.OutcomeUnknown)
            val account = checkNotNull(session.accountScope())
            directory.resolve("$account-0.json").writeText("{truncated")
            val restarted = ExerciseRecordRepository(api, session, PendingRecordStore(directory))
            val pending = restarted.pendingRecord()!!
            assertEquals(snapshot().candidateId, pending.candidateId); assertEquals(snapshot().request, pending.request)
            assertTrue(restarted.createRecord(pending) is RecordSaveResult.OutcomeUnknown)
            session.activate(tokens(2, 1)); assertNull(restarted.pendingRecord())
        } finally { directory.listFiles()?.forEach { it.delete() }; directory.delete() }
    }

    @Test fun resendCooldownIncludesWaitTimeAndLockoutHasSeparateMessage() = runBlocking {
        val repository = AuthRepository(AuthApi(AuthApiTransport { _, _ -> ApiResponse(429, """{"code":"EMAIL_RESEND_TOO_SOON"}""", 42) }))
        assertEquals(AuthResult.Failure(AuthProblem.RESEND_WAIT, 42), repository.sendVerificationCode("member@example.test"))
        val locked = AuthRepository(AuthApi(AuthApiTransport { _, _ -> ApiResponse(429, """{"code":"EMAIL_VERIFICATION_LOCKED"}""") }))
        assertEquals(AuthResult.Failure(AuthProblem.CODE_LOCKED), locked.verifyCode("a", "123456"))
    }

    @Test fun oversizedOptionalMeasurementsCannotBlockTheWorkoutSummary() {
        val sample = PoseAngleSample(1000, PoseAngle.entries.associateWith { 90.1234567890123 })
        val measurements = (1..2000).map { RepetitionPoseMeasurement(1, it, MeasuredSide.LEFT, sample, sample, sample, false) }
        assertNull(com.scare.app.data.mapper.PoseMeasurementExport.repetitions(ExerciseType.SQUAT, measurements))
        val small = com.scare.app.data.mapper.PoseMeasurementExport.repetitions(ExerciseType.SQUAT, measurements.take(12))
        assertNotNull(small); assertTrue(small!!.toByteArray().size < 262144)
    }

    @Test fun goalBoundsMatchStorageLimits() {
        assertFalse(RepetitionGoalDraft("1", "101").isValid)
        assertFalse(RepetitionGoalDraft("21", "100").isValid)
        assertTrue(RepetitionGoalDraft("20", "100").isValid)
        assertFalse(PlankSetupDraft("1", "101").isValid)
        assertFalse(PlankSetupDraft("86401", "1").isValid)
        assertTrue(PlankSetupDraft("30", "100").isValid)
    }

    @Test fun plankLongGapIsExcludedAndNextContinuousFrameStartsCountingAgain() {
        val clock = PlankTestClock()
        val runtime = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality), PlankSessionConfig(PlankWorkoutGoal(30000, 1)))
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feed(time: Long) { clock.now = time; runtime.onFrame(plankFrame(time), runtime.captureInput(time)) }
        feed(1000); feed(31000)
        assertNull(runtime.snapshot().outcome); assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)
        feed(32000); assertEquals(1000L, runtime.snapshot().acceptedHoldDurationMs)
        runtime.onUserEvent(WorkoutUserEvent.PAUSE); runtime.onUserEvent(WorkoutUserEvent.RESUME)
        feed(61000); assertEquals(1000L, runtime.snapshot().acceptedHoldDurationMs)
    }

    @Test fun lungeCountsIdenticallyInBothFacingDirections() {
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
        assertEquals(1, b)

    }
}
