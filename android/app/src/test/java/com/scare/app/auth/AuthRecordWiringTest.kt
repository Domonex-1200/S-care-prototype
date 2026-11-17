package com.scare.app.auth

import com.scare.app.analysis.common.*
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.auth.AppIntegrationViewModel
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.session.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.net.SocketTimeoutException

class AuthRecordWiringTest {
    private val start = Instant.parse("2026-10-21T00:00:00Z")
    private fun snapshot(type: ExerciseType): RecordSaveSnapshot =
        if (type == ExerciseType.PLANK) RecordSaveSnapshot.from(
            PlankSessionOutcome(PlankSessionConfig(PlankWorkoutGoal(1000, 1)), listOf(1000L), start, start.plusSeconds(2), 2000))
        else RecordSaveSnapshot.from(WorkoutSaveCandidate(
            "test-" + type.name, RepetitionWorkoutGoal(type, 2, 1), 1, emptyList(), 1,
            start, start.plusSeconds(2), 2000))
    private fun success(payload: String) = ApiResponse(201,
        """{"recordId":1,"createdAt":"""" + start + "\"," + payload.removePrefix("{"))
    private fun owner(transport: ApiTransport) = AppIntegrationViewModel("https://example.test",
        AuthApiTransport { _, _ -> ApiResponse(200, """{"accessToken":"test-T","refreshToken":"test-R","tokenType":"Bearer"}""") }, transport)
    private suspend fun login(owner: AppIntegrationViewModel) {
        val response = owner.authRepository.login("a", "x") as AuthResult.Success
        owner.session.activate(response.value)
    }
    @Test fun authenticatedProviderSavesAllFourExerciseSummaries() = runBlocking {
        var calls = 0
        val owner = owner(ApiTransport { method, _, token, id, payload ->
            assertEquals("POST", method); assertEquals("test-T", token)
            assertFalse(id.isNullOrBlank()); calls++
            success(checkNotNull(payload))
        })
        val persistence = checkNotNull(owner.persistence)
        assertEquals(RecordSaveResult.Unauthenticated, persistence.save(snapshot(ExerciseType.SQUAT)))
        assertEquals(0, calls)
        login(owner)
        ExerciseType.entries.forEach { assertTrue(persistence.save(snapshot(it)) is RecordSaveResult.Saved) }
        assertEquals(4, calls)
    }
    @Test fun sameProviderIsUsedByListAndDetail() = runBlocking {
        val request = snapshot(ExerciseType.SQUAT).request
        val payload = com.google.gson.GsonBuilder().serializeNulls().create().toJson(request)
        val record = success(payload).body
        val paths = mutableListOf<String>()
        val owner = owner(ApiTransport { method, path, token, _, _ ->
            assertEquals("GET", method); assertEquals("test-T", token); paths += path
            ApiResponse(200, if (path.contains("?")) """{"content":[""" + record +
                """],"page":0,"size":20,"totalElements":1,"totalPages":1}""" else record)
        })
        login(owner)
        val repository = checkNotNull(owner.recordRepository)
        assertTrue(repository.listRecords() is RecordReadResult.Success)
        assertTrue(repository.getRecord(1) is RecordReadResult.Success)
        assertEquals(listOf("/api/v1/exercise-records?page=0&size=20", "/api/v1/exercise-records/1"), paths)
    }
    @Test fun uncertaintyAndAccountFingerprintRemainOnSameOwner() = runBlocking {
        var calls = 0
        val owner = owner(ApiTransport { _, _, _, _, _ -> calls++; throw SocketTimeoutException() })
        login(owner)
        val persistence = checkNotNull(owner.persistence)
        val candidate = snapshot(ExerciseType.SQUAT)
        assertTrue(persistence.save(candidate) is RecordSaveResult.OutcomeUnknown)
        assertSame(persistence, owner.persistence)
        owner.session.activate(TokenResponse("other-test-T", "other-test-R", "Bearer"))
        assertEquals(RecordSaveResult.AuthContextChanged, persistence.save(candidate))
        assertEquals(1, calls)
    }
}
