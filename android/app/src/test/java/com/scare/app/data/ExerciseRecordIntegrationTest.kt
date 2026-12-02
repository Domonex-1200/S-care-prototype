package com.scare.app.data

import com.scare.app.analysis.common.*
import com.scare.app.data.mapper.*
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.exercise.session.WorkoutRecordSaveAdapter
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.session.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import com.scare.app.presentation.exercise.session.WorkoutRuntimeFixture
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.time.Instant

class ExerciseRecordIntegrationTest {
    private val start = Instant.parse("2026-10-21T00:00:00Z")
    private fun summary(type: ExerciseType = ExerciseType.SQUAT) = ExerciseSessionSummary(
        type, start, start.plusSeconds(5), 4000, if (type == ExerciseType.PLANK) null else 2,
        if (type == ExerciseType.PLANK) 1000 else null, null, emptyList())
    private fun candidate(type: ExerciseType = ExerciseType.SQUAT, id: String = "candidate-A") =
        WorkoutSaveCandidate(id, RepetitionWorkoutGoal(type, 3, 2), 1, emptyList(), 2, start, start.plusSeconds(5), 4000)
    private fun body(type: String = "SQUAT", count: Int = 2) =
        """{"recordId":1,"exerciseType":"$type","startedAt":"$start","endedAt":"${start.plusSeconds(5)}",
            "durationMs":4000,"repetitionCount":$count,"holdDurationMs":null,"score":null,
            "feedbackCodes":[],"createdAt":"${start.plusSeconds(6)}"}"""
    private fun repo(transport: ApiTransport, token: AccessTokenProvider = AccessTokenProvider { "test-only-token" }) =
        ExerciseRecordRepository(ExerciseRecordApi(transport), token)
    private fun error(status: Int, code: String) = ApiResponse(status, """{"code":"$code","message":"not used"}""")

    @Test fun `all repetition wire names preserve accepted values and null hold`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach {
            val request = ExerciseRecordMapper.request(summary(it))
            assertEquals(it.name, request.exerciseType)
            assertEquals(2, request.repetitionCount)
            assertNull(request.holdDurationMs)
            assertEquals(start.toString(), request.startedAt)
            assertEquals(start.plusSeconds(5).toString(), request.endedAt)
            assertEquals(4000L, request.durationMs)
            assertNull(request.score)
            assertEquals(emptyList<String>(), request.feedbackCodes)
        }
    }
    @Test fun `plank maps accepted hold independently from session time`() {
        val request = ExerciseRecordMapper.request(summary(ExerciseType.PLANK))
        assertEquals("PLANK", request.exerciseType)
        assertNull(request.repetitionCount)
        assertEquals(1000L, request.holdDurationMs)
        assertEquals(4000L, request.durationMs)
    }
    @Test fun `final feedback and score are never inferred from live data`() {
        val request = ExerciseRecordMapper.request(summary().copy(score = 99, feedbackCodes = listOf(object : FeedbackCode { override val value = "TEST_FEEDBACK" })))
        assertNull(request.score)
        assertTrue(request.feedbackCodes.isEmpty())
    }
    @Test fun `201 validated record is saved and duplicate completion is cached`() = runBlocking {
        var calls = 0
        val repository = repo(ApiTransport { _, _, _, _, _ -> calls++; ApiResponse(201, body()) })
        val snapshot = RecordSaveSnapshot.from(candidate())
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.Saved)
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.Saved)
        assertEquals(1, calls)
    }
    @Test fun `retry after lost response uses identical candidate and serialized payload`() = runBlocking {
        val ids = mutableListOf<String?>()
        val bodies = mutableListOf<String?>()
        val repository = repo(ApiTransport { _, _, _, id, body ->
            ids += id; bodies += body
            if (ids.size == 1) throw SocketTimeoutException()
            ApiResponse(201, body())
        })
        val snapshot = RecordSaveSnapshot.from(candidate())
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.OutcomeUnknown)
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.Saved)
        assertEquals(listOf("candidate-A", "candidate-A"), ids)
        assertEquals(bodies[0], bodies[1])
        assertTrue(checkNotNull(bodies[0]).contains("\"holdDurationMs\":null"))
        assertFalse(checkNotNull(bodies[0]).contains("Pose"))
    }
    @Test fun `invalid or mismatched 201 is unknown rather than saved`() = runBlocking {
        listOf("{}", body(count = 3)).forEach { json ->
            assertTrue(repo(ApiTransport { _, _, _, _, _ -> ApiResponse(201, json) })
                .createRecord(RecordSaveSnapshot.from(candidate())) is RecordSaveResult.OutcomeUnknown)
        }
    }
    @Test fun `first explicit validation rejection can confirm no save`() = runBlocking {
        assertEquals(RecordSaveResult.ConfirmedRejected("VALIDATION_ERROR"),
            repo(ApiTransport { _, _, _, _, _ -> error(400, "VALIDATION_ERROR") })
                .createRecord(RecordSaveSnapshot.from(candidate())))
    }
    @Test fun `401 and 403 recognized codes are definite only without uncertain history`() = runBlocking {
        listOf(401 to "AUTH_TOKEN_EXPIRED", 403 to "AUTH_FORBIDDEN").forEach { (status, code) ->
            assertTrue(repo(ApiTransport { _, _, _, _, _ -> error(status, code) })
                .createRecord(RecordSaveSnapshot.from(candidate())) is RecordSaveResult.ConfirmedRejected)
        }
    }
    @Test fun `rejection following timeout cannot authorize return to exercise`() = runBlocking {
        var calls = 0
        val repository = repo(ApiTransport { _, _, _, _, _ ->
            if (++calls == 1) throw SocketTimeoutException()
            error(400, "VALIDATION_ERROR")
        })
        val snapshot = RecordSaveSnapshot.from(candidate())
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.OutcomeUnknown)
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.OutcomeUnknown)
    }
    @Test fun `409 is explicit blocker never saved and no new candidate issued`() = runBlocking {
        val ids = mutableListOf<String?>()
        val repository = repo(ApiTransport { _, _, _, id, _ -> ids += id; error(409, "EXERCISE_RECORD_IDEMPOTENCY_CONFLICT") })
        val snapshot = RecordSaveSnapshot.from(candidate())
        assertEquals(RecordSaveResult.IdempotencyConflict, repository.createRecord(snapshot))
        assertEquals(listOf("candidate-A"), ids)
    }
    @Test fun `5xx unexpected code and redirect cannot confirm failure`() = runBlocking {
        listOf(error(500, "INTERNAL_SERVER_ERROR"), error(400, "SOMETHING_NEW"), ApiResponse(302, "")).forEach { response ->
            assertTrue(repo(ApiTransport { _, _, _, _, _ -> response })
                .createRecord(RecordSaveSnapshot.from(candidate())) is RecordSaveResult.OutcomeUnknown)
        }
    }
    @Test fun `missing auth never sends request and never saves`() = runBlocking {
        val repository = repo(ApiTransport { _, _, _, _, _ -> error("must not send") }, AccessTokenProvider { null })
        assertEquals(RecordSaveResult.Unauthenticated, repository.createRecord(RecordSaveSnapshot.from(candidate())))
        assertEquals(RecordReadResult.Unauthenticated, repository.listRecords())
        assertEquals(RecordReadResult.Unauthenticated, repository.getRecord(1))
    }
    @Test fun `changed auth cannot silently retry under another account`() = runBlocking {
        var token = "test-A"
        var calls = 0
        val repository = repo(ApiTransport { _, _, _, _, _ -> calls++; throw SocketTimeoutException() }, AccessTokenProvider { token })
        val snapshot = RecordSaveSnapshot.from(candidate())
        repository.createRecord(snapshot)
        token = "test-B"
        assertEquals(RecordSaveResult.AuthContextChanged, repository.createRecord(snapshot))
        assertEquals(1, calls)
    }
    @Test fun `same id different local payload is blocked before network`() = runBlocking {
        var calls = 0
        val repository = repo(ApiTransport { _, _, _, _, _ -> calls++; throw SocketTimeoutException() })
        repository.createRecord(RecordSaveSnapshot.from(candidate()))
        val changed = candidate().copy(currentSetRepetitions = 1)
        assertEquals(RecordSaveResult.LocalPayloadConflict, repository.createRecord(RecordSaveSnapshot.from(changed)))
        assertEquals(1, calls)
    }
    @Test fun `save adapter uses candidate id not attempt id across retry`() = runBlocking {
        val f = SessionTestFixture()
        f.start(); f.emit(1); f.save()
        val ids = mutableListOf<String?>()
        val payloads = mutableListOf<String?>()
        var calls = 0
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, id, payload ->
            ids += id; payloads += payload
            if (++calls == 1) error(400, "VALIDATION_ERROR") else ApiResponse(201, body(count = 1)
                .replace(start.plusSeconds(5).toString(), start.toString()).replace("\"durationMs\":4000", "\"durationMs\":0"))
        }))
        val candidate = checkNotNull(f.state.saveCandidate)
        val first = checkNotNull(f.state.saveAttempt)
        adapter.save(candidate, first) { c, r, s -> f.controller.onSaveResult(c, r, s) }
        assertEquals(WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE, f.state.progress)
        f.clock.advance(5000)
        f.controller.retrySave()
        val retry = checkNotNull(f.state.saveAttempt)
        assertNotEquals(first.requestId, retry.requestId)
        adapter.save(candidate, retry) { c, r, s -> f.controller.onSaveResult(c, r, s) }
        assertEquals(listOf(candidate.candidateId, candidate.candidateId), ids)
        assertEquals(payloads[0], payloads[1])
        assertEquals(WorkoutEndReason.PARTIAL_RECORD_SAVED, f.state.outcome?.reason)
    }
    @Test fun `conflict adapter does not disguise unsupported controller result`() = runBlocking {
        val f = SessionTestFixture(); f.start(); f.save()
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, _, _ -> error(409, "EXERCISE_RECORD_IDEMPOTENCY_CONFLICT") }))
        val result = adapter.save(checkNotNull(f.state.saveCandidate), checkNotNull(f.state.saveAttempt)) { _, _, _ -> fail("No false status") }
        assertEquals(RecordSaveResult.IdempotencyConflict, result)
        assertEquals(WorkoutSessionProgress.SAVE_PENDING, f.state.progress)
    }
    @Test fun `normal local completion remains completed after network failure`() = runBlocking {
        val f = SessionTestFixture(repetitions = 1, sets = 1)
        f.start(); f.emit(1)
        val outcome = checkNotNull(f.state.outcome)
        val snapshot = RecordSaveSnapshot.from(outcome) { "stable-goal" }
        assertTrue(repo(ApiTransport { _, _, _, _, _ -> throw SocketTimeoutException() })
            .createRecord(snapshot) is RecordSaveResult.OutcomeUnknown)
        assertEquals(WorkoutEndReason.GOAL_COMPLETED, outcome.reason)
        assertEquals(ExerciseSessionStatus.COMPLETED, f.state.sessionStatus)
        assertEquals(1, outcome.totalRepetitions)
    }
    @Test fun `discarded outcome cannot become record`() {
        val f = SessionTestFixture(); f.start(); f.controller.requestExit(); f.controller.requestDiscard(); f.controller.confirmDiscard()
        assertThrows(IllegalArgumentException::class.java) { RecordSaveSnapshot.from(checkNotNull(f.state.outcome)) }
    }
    @Test fun `list and detail use exact paths and preserve server pagination without calendar assumptions`() = runBlocking {
        val paths = mutableListOf<String>()
        val repository = repo(ApiTransport { method, path, _, id, payload ->
            assertEquals("GET", method); assertNull(id); assertNull(payload); paths += path
            ApiResponse(200, if (path.contains("?")) """{"content":[${body()}],"page":0,"size":20,"totalElements":1,"totalPages":1}""" else body())
        })
        val page = repository.listRecords() as RecordReadResult.Success
        assertEquals(1, page.value.content.size)
        assertEquals(start, page.value.content[0].startedAt)
        assertTrue(repository.getRecord(1) is RecordReadResult.Success)
        assertEquals(listOf("/api/v1/exercise-records?page=0&size=20", "/api/v1/exercise-records/1"), paths)
    }
    @Test fun `invalid page inputs and http base urls rejected`() {
        assertThrows(IllegalArgumentException::class.java) { ApiClient("http://10.0.2.2:8080") }
        assertThrows(IllegalArgumentException::class.java) { ApiClient("https://user:pass@example.test") }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo(ApiTransport { _, _, _, _, _ -> error("unused") }).listRecords(-1) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo(ApiTransport { _, _, _, _, _ -> error("unused") }).listRecords(size = 101) } }
    }

    @Test fun `plank outcome preserves accepted total and distinguishes completed and rest exit goals`() {
        val config = PlankSessionConfig(PlankWorkoutGoal(1000, 2))
        val outcome = PlankSessionOutcome(config, listOf(1000L, 1000L), start, start.plusSeconds(10), 9000)
        val snapshot = RecordSaveSnapshot.from(outcome) { "plank-final" }
        assertEquals("plank-final", snapshot.candidateId)
        assertEquals(2000L, snapshot.request.holdDurationMs)
        assertEquals(9000L, snapshot.request.durationMs)
        assertNull(snapshot.request.repetitionCount)
        val partial = PlankSessionOutcome(config, listOf(1000L), start, start.plusSeconds(10), 9000)
        val partialRecord = RecordSaveSnapshot.from(partial).request
        assertEquals(1000L, partialRecord.holdDurationMs)
        assertEquals("PARTIAL_RECORD_SAVED", partialRecord.sessionDetails?.endReason)
        assertEquals(2, partialRecord.sessionDetails?.goal?.setCount)
        assertEquals(1, partialRecord.sessionDetails?.sets?.size)
    }
    @Test fun `snapshot stays frozen when time and source progress change`() {
        val f = SessionTestFixture(); f.start(); f.emit(1); f.save()
        val snapshot = RecordSaveSnapshot.from(checkNotNull(f.state.saveCandidate))
        val frozen = snapshot.request
        f.clock.advance(5000)
        f.resolve(WorkoutSaveStatus.NOT_SAVED_CONFIRMED)
        f.controller.returnToWorkout()
        f.emit(1); f.emit(2)
        assertSame(frozen, snapshot.request)
        assertEquals(1, snapshot.request.repetitionCount)
        assertEquals(0L, snapshot.request.durationMs)
    }
    @Test fun `handoff captures identity once and needs no adapter to preserve local result`() {
        val navigation = com.scare.app.presentation.navigation.ExerciseNavigationViewModel()
        navigation.openExerciseSelection(); navigation.selectExercise(ExerciseType.SQUAT); navigation.continueFromDetail()
        navigation.editRepetitions("1"); navigation.editSets("1"); navigation.startRepetitionSession()
        val entry = checkNotNull(navigation.sessionEntry)
        val f = SessionTestFixture(1, 1); f.start(); f.emit(1)
        assertTrue(navigation.showResult(entry, f.state))
        val candidate = checkNotNull(navigation.recordSaveSnapshot)
        assertFalse(navigation.showResult(entry, f.state))
        navigation.retryCompletedRecordSave()
        assertSame(candidate, navigation.recordSaveSnapshot)
        assertNull(navigation.recordSaveResult)
        assertFalse(navigation.isRecordSaveInFlight)
        assertEquals(1, navigation.result?.totalRepetitions)
    }

    @Test fun `explicit unknown resolution keeps candidate and original attempt identity`() = runBlocking {
        val f = SessionTestFixture(); f.start(); f.emit(1); f.save()
        val initial = checkNotNull(f.state.saveAttempt)
        var calls = 0
        val ids = mutableListOf<String?>()
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, id, _ ->
            ids += id
            if (++calls == 1) throw SocketTimeoutException()
            ApiResponse(201, body(count = 1).replace(start.plusSeconds(5).toString(), start.toString())
                .replace("\"durationMs\":4000", "\"durationMs\":0"))
        }))
        val snapshot = checkNotNull(f.state.saveCandidate)
        adapter.save(snapshot, initial) { c, r, s -> f.controller.onSaveResult(c, r, s) }
        assertEquals(WorkoutSaveStatus.OUTCOME_UNKNOWN, f.state.saveAttempt?.status)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.returnToWorkout().disposition)
        val unknown = checkNotNull(f.state.saveAttempt)
        adapter.resolveUnknown(snapshot, unknown) { c, r, s -> f.controller.onSaveResult(c, r, s) }
        assertEquals(initial.requestId, f.state.outcome?.savedRequestId)
        assertEquals(listOf(snapshot.candidateId, snapshot.candidateId), ids)
    }

    @Test fun `invalid UTC wire interval never prevents completed local result`() {
        val navigation = com.scare.app.presentation.navigation.ExerciseNavigationViewModel()
        navigation.openExerciseSelection(); navigation.selectExercise(ExerciseType.SQUAT); navigation.continueFromDetail()
        navigation.editRepetitions("1"); navigation.editSets("1"); navigation.startRepetitionSession()
        val entry = checkNotNull(navigation.sessionEntry)
        val f = SessionTestFixture(1, 1); f.start(); f.emit(1)
        val outcome = checkNotNull(f.state.outcome)
        val invalidWireState = f.state.copy(outcome = outcome.copy(endedAt = outcome.startedAt.minusSeconds(1)))
        assertTrue(navigation.showResult(entry, invalidWireState))
        assertEquals(1, navigation.result?.totalRepetitions)
        assertEquals(RecordSaveResult.InvalidSummary, navigation.recordSaveResult)
        assertNull(navigation.recordSaveSnapshot)
        assertNull(navigation.sessionEntry)
    }

    @Test fun `duplicate rejected attempt never issues a late second post`() = runBlocking {
        val f = SessionTestFixture(); f.start(); f.save()
        var calls = 0
        var notifications = 0
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, _, _ ->
            calls++; error(400, "VALIDATION_ERROR")
        }))
        val candidate = checkNotNull(f.state.saveCandidate)
        val attempt = checkNotNull(f.state.saveAttempt)
        val accept: (String, String, WorkoutSaveStatus) -> Unit = { c, r, s ->
            notifications++; f.controller.onSaveResult(c, r, s)
        }
        adapter.save(candidate, attempt, accept)
        f.controller.returnToWorkout()
        adapter.save(candidate, attempt, accept)
        assertEquals(1, calls)
        assertEquals(1, notifications)
        assertEquals(WorkoutSessionProgress.PREPARING, f.state.progress)
        assertNull(f.state.saveConflict)
    }

    @Test fun `transport cancellation records unknown once before rethrowing`() = runBlocking {
        val f = SessionTestFixture(); f.start(); f.emit(1); f.save()
        val candidate = checkNotNull(f.state.saveCandidate)
        val attempt = checkNotNull(f.state.saveAttempt)
        val cancellation = CancellationException("uncertain transport")
        var calls = 0
        val notifications = mutableListOf<WorkoutSaveStatus>()
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, _, _ -> calls++; throw cancellation }))
        val accept: (String, String, WorkoutSaveStatus) -> Unit = { c, r, s ->
            notifications += s; f.controller.onSaveResult(c, r, s)
        }
        val thrown = try {
            adapter.save(candidate, attempt, accept)
            fail("Cancellation must propagate")
            null
        } catch (caught: CancellationException) { caught }
        // Coroutine stack recovery may copy the exception; its original must remain in the cause chain.
        assertNotNull(thrown)
        assertEquals(cancellation.message, thrown?.message)
        assertTrue(generateSequence(thrown as Throwable?) { it.cause }.any { it === cancellation })
        assertEquals(listOf(WorkoutSaveStatus.OUTCOME_UNKNOWN), notifications)
        assertEquals(WorkoutSaveStatus.OUTCOME_UNKNOWN, f.state.saveAttempt?.status)
        assertEquals(attempt.requestId, f.state.saveAttempt?.requestId)
        assertEquals(candidate.candidateId, f.state.saveAttempt?.candidateId)
        assertSame(candidate, f.state.saveCandidate)
        assertTrue(adapter.save(candidate, attempt, accept) is RecordSaveResult.OutcomeUnknown)
        assertEquals(1, calls)
        assertEquals(1, notifications.size)
        assertNull(f.state.saveConflict)
    }

    @Test fun `resolve after cancellation preserves candidate request and payload`() = runBlocking {
        val f = SessionTestFixture(); f.start(); f.emit(1); f.save()
        val candidate = checkNotNull(f.state.saveCandidate)
        val attempt = checkNotNull(f.state.saveAttempt)
        val ids = mutableListOf<String?>()
        val payloads = mutableListOf<String?>()
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, id, payload ->
            ids += id; payloads += payload
            if (ids.size == 1) throw CancellationException("uncertain transport")
            ApiResponse(201, body(count = 1).replace(start.plusSeconds(5).toString(), start.toString())
                .replace("\"durationMs\":4000", "\"durationMs\":0"))
        }))
        val accept: (String, String, WorkoutSaveStatus) -> Unit = { c, r, s -> f.controller.onSaveResult(c, r, s); Unit }
        try { adapter.save(candidate, attempt, accept); fail("Cancellation must propagate") }
        catch (_: CancellationException) { }
        f.clock.advance(5000)
        val result = adapter.resolveUnknown(candidate, checkNotNull(f.state.saveAttempt), accept)
        assertTrue(result is RecordSaveResult.Saved)
        assertEquals(listOf(candidate.candidateId, candidate.candidateId), ids)
        assertEquals(payloads[0], payloads[1])
        assertEquals(attempt.requestId, f.state.outcome?.savedRequestId)
        assertEquals(candidate.candidateId, f.state.outcome?.candidateId)
        assertEquals(WorkoutEndReason.PARTIAL_RECORD_SAVED, f.state.outcome?.reason)
        assertNull(f.state.saveConflict)
    }

    @Test fun `rejection after cancelled transport never confirms not saved or renotifies unknown`() = runBlocking {
        listOf(400 to "VALIDATION_ERROR", 401 to "AUTH_TOKEN_EXPIRED", 403 to "AUTH_FORBIDDEN").forEach { (status, code) ->
            val f = SessionTestFixture(); f.start(); f.save()
            val candidate = checkNotNull(f.state.saveCandidate)
            val notifications = mutableListOf<WorkoutSaveStatus>()
            var calls = 0
            val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, _, _ ->
                if (++calls == 1) throw CancellationException("uncertain transport")
                error(status, code)
            }))
            val accept: (String, String, WorkoutSaveStatus) -> Unit = { c, r, s ->
                notifications += s; f.controller.onSaveResult(c, r, s)
            }
            try { adapter.save(candidate, checkNotNull(f.state.saveAttempt), accept); fail("Cancellation must propagate") }
            catch (_: CancellationException) { }
            assertTrue(adapter.resolveUnknown(candidate, checkNotNull(f.state.saveAttempt), accept) is RecordSaveResult.OutcomeUnknown)
            assertEquals(listOf(WorkoutSaveStatus.OUTCOME_UNKNOWN), notifications)
            assertEquals(WorkoutSaveStatus.OUTCOME_UNKNOWN, f.state.saveAttempt?.status)
            assertEquals(WorkoutEventDisposition.REJECTED, f.controller.returnToWorkout().disposition)
            assertNull(f.state.outcome)
            assertNull(f.state.saveConflict)
        }
    }

    @Test fun `cancelled job with late server success reconciles once without another post`() = runBlocking {
        val f = SessionTestFixture(); f.start(); f.emit(1); f.save()
        val candidate = checkNotNull(f.state.saveCandidate)
        val attempt = checkNotNull(f.state.saveAttempt)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val rethrown = AtomicBoolean()
        val calls = AtomicInteger()
        val notifications = mutableListOf<WorkoutSaveStatus>()
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, _, _ ->
            calls.incrementAndGet()
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            ApiResponse(201, body(count = 1).replace(start.plusSeconds(5).toString(), start.toString())
                .replace("\"durationMs\":4000", "\"durationMs\":0"))
        }))
        val accept: (String, String, WorkoutSaveStatus) -> Unit = { c, r, s ->
            notifications += s; f.controller.onSaveResult(c, r, s)
        }
        val job = launch(Dispatchers.Default) {
            try { adapter.save(candidate, attempt, accept) }
            catch (cancelled: CancellationException) { rethrown.set(true); throw cancelled }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { started.await(5, TimeUnit.SECONDS) })
            job.cancel()
        } finally { release.countDown() }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(rethrown.get())
        assertEquals(listOf(WorkoutSaveStatus.OUTCOME_UNKNOWN), notifications)
        val unknown = checkNotNull(f.state.saveAttempt)
        assertEquals(attempt.requestId, unknown.requestId)
        assertEquals(WorkoutSaveStatus.OUTCOME_UNKNOWN, unknown.status)
        assertTrue(adapter.resolveUnknown(candidate, unknown, accept) is RecordSaveResult.Saved)
        assertTrue(adapter.resolveUnknown(candidate, unknown, accept) is RecordSaveResult.Saved)
        assertTrue(adapter.save(candidate, attempt, accept) is RecordSaveResult.Saved)
        assertEquals(1, calls.get())
        assertEquals(listOf(WorkoutSaveStatus.OUTCOME_UNKNOWN, WorkoutSaveStatus.SAVED), notifications)
        assertEquals(attempt.requestId, f.state.outcome?.savedRequestId)
        assertNull(f.state.saveConflict)
    }

    @Test fun `cancelled save never reopens disposed runtime owner`() = runBlocking {
        val f = WorkoutRuntimeFixture()
        f.start()
        f.runtime.onUserEvent(WorkoutUserEvent.REQUEST_EXIT)
        f.runtime.onUserEvent(WorkoutUserEvent.SAVE_AND_EXIT)
        val candidate = checkNotNull(f.state.saveCandidate)
        val attempt = checkNotNull(f.state.saveAttempt)
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, _, _ ->
            f.runtime.close()
            throw CancellationException("owner disposed")
        }))
        var ignored = false
        try {
            adapter.save(candidate, attempt) { c, r, s ->
                ignored = f.runtime.acceptSaveResult(c, r, s) == null
            }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
        assertTrue(ignored)
        assertNull(f.runtime.captureInput(10000))
        assertNull(f.state.outcome)
    }

    @Test fun `list accepts null feedback and preserves its absence`() = runBlocking {
        val row = body().replace("\"feedbackCodes\":[]", "\"feedbackCodes\":null")
        val repository = repo(ApiTransport { _, _, _, _, _ ->
            ApiResponse(200, """{"content":[$row],"page":0,"size":20,"totalElements":1,"totalPages":1}""")
        })
        val result = repository.listRecords()
        assertTrue(result is RecordReadResult.Success)
        val page = (result as RecordReadResult.Success).value
        assertEquals(1, page.content.size)
        assertNull(page.content.single().feedbackCodes)
    }

    @Test fun `detail accepts null feedback and preserves its absence`() = runBlocking {
        val repository = repo(ApiTransport { _, _, _, _, _ ->
            ApiResponse(200, body().replace("\"feedbackCodes\":[]", "\"feedbackCodes\":null"))
        })
        val result = repository.getRecord(1)
        assertTrue(result is RecordReadResult.Success)
        assertNull((result as RecordReadResult.Success).value.feedbackCodes)
    }

    @Test fun `read model distinguishes null feedback from an empty array in one page`() = runBlocking {
        val absent = body().replace("\"feedbackCodes\":[]", "\"feedbackCodes\":null")
        val empty = body().replace("\"recordId\":1", "\"recordId\":2")
        val repository = repo(ApiTransport { _, _, _, _, _ ->
            ApiResponse(200, """{"content":[$absent,$empty],"page":0,"size":20,"totalElements":2,"totalPages":1}""")
        })
        val page = (repository.listRecords() as RecordReadResult.Success).value
        assertNull(page.content[0].feedbackCodes)
        assertEquals(emptyList<String>(), page.content[1].feedbackCodes)
        assertNotEquals(page.content[0].feedbackCodes, page.content[1].feedbackCodes)
    }

    @Test fun `create still writes empty feedback and null success response stays unknown`() = runBlocking {
        val payloads = mutableListOf<String?>()
        val repository = repo(ApiTransport { _, _, _, _, payload ->
            payloads += payload
            ApiResponse(201, if (payloads.size == 1)
                body().replace("\"feedbackCodes\":[]", "\"feedbackCodes\":null") else body())
        })
        val snapshot = RecordSaveSnapshot.from(candidate())
        assertEquals(emptyList<String>(), snapshot.request.feedbackCodes)
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.OutcomeUnknown)
        assertTrue(checkNotNull(payloads.single()).contains("\"feedbackCodes\":[]"))
        assertTrue(repository.createRecord(snapshot) is RecordSaveResult.Saved)
        assertEquals(payloads[0], payloads[1])
    }

    @Test fun `cancellation after late rejection keeps repository uncertainty for later rejection`() = runBlocking {
        val f = SessionTestFixture(); f.start(); f.save()
        val candidate = checkNotNull(f.state.saveCandidate)
        val attempt = checkNotNull(f.state.saveAttempt)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val notifications = mutableListOf<WorkoutSaveStatus>()
        val adapter = WorkoutRecordSaveAdapter(repo(ApiTransport { _, _, _, _, _ ->
            if (calls.incrementAndGet() == 1) {
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                error(400, "VALIDATION_ERROR")
            } else error(403, "AUTH_FORBIDDEN")
        }))
        val accept: (String, String, WorkoutSaveStatus) -> Unit = { c, r, s ->
            notifications += s; f.controller.onSaveResult(c, r, s)
        }
        val job = launch(Dispatchers.Default) { adapter.save(candidate, attempt, accept) }
        try {
            assertTrue(withContext(Dispatchers.IO) { started.await(5, TimeUnit.SECONDS) })
            job.cancel()
        } finally { release.countDown() }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(WorkoutSaveStatus.OUTCOME_UNKNOWN, f.state.saveAttempt?.status)
        assertTrue(adapter.resolveUnknown(candidate, checkNotNull(f.state.saveAttempt), accept) is RecordSaveResult.OutcomeUnknown)
        assertEquals(listOf(WorkoutSaveStatus.OUTCOME_UNKNOWN), notifications)
        assertEquals(WorkoutSaveStatus.OUTCOME_UNKNOWN, f.state.saveAttempt?.status)
        assertEquals(WorkoutEventDisposition.REJECTED, f.controller.returnToWorkout().disposition)
        assertNull(f.state.saveConflict)
    }
}
