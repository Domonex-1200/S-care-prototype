package com.scare.app.presentation.routine

import com.google.gson.JsonParser
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.RoutineApi
import com.scare.app.data.remote.RoutineResponseMapper
import com.scare.app.data.remote.TokenResponse
import com.scare.app.data.repository.RoutineDelete
import com.scare.app.data.repository.RoutineRepository
import com.scare.app.routine.RoutineTemplate
import com.scare.app.routine.RoutineTemplateOrigin
import com.scare.app.data.repository.RoutineSave
import com.scare.app.data.repository.RoutineSaveProblem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RoutineWriteTest {
    private val session = InMemoryAuthSession().apply { activate(TokenResponse("access", "refresh", "Bearer")) }
    private val revision = session.authContextRevision.value
    private val itemId = "00000000-0000-0000-0000-000000000001"

    @Test fun createSendsGoalsInDraftOrderAndAcceptsServerAssignedIds() = runBlocking {
        val name = "하체 \"루틴\""
        val draft = RoutineDraft(name = name).add(ExerciseType.SQUAT).add(ExerciseType.PLANK).add(ExerciseType.SQUAT)
            .update(1, target = "8", sets = "2", rest = "2.5")
            .update(2, target = "12.5", sets = "3", rest = "0")
            .update(3, target = "5", sets = "1", rest = "1")
            .move(3, -1)
        val response = body(7, 0, name, listOf(
            entry(1, ExerciseType.SQUAT, 8, 2, 2500), entry(2, ExerciseType.SQUAT, 5, 1, 1000),
            entry(3, ExerciseType.PLANK, 12500, 3, 0)
        ))
        val repo = repository { url ->
            assertEquals("/api/v1/routines", url.file)
            connection(url, 201, response) { method, json ->
                assertEquals("POST", method)
                assertEquals(name, json["name"].asString)
                assertFalse(json.has("expectedRevision"))
                val items = json["items"].asJsonArray.map { it.asJsonObject }
                assertEquals(listOf("SQUAT", "SQUAT", "PLANK"), items.map { it["exerciseType"].asString })
                assertTrue(items.none { it.has("routineItemId") || it.has("position") || it.has("localKey") })
                assertEquals(2500L, items[0]["restAfterMs"].asLong)
                assertEquals(5, items[1]["goal"].asJsonObject["repetitionsPerSet"].asInt)
                val hold = items[2]["goal"].asJsonObject
                assertEquals(3, hold["setCount"].asInt)
                assertEquals(12500L, hold["holdDurationMsPerSet"].asLong)
                assertFalse(hold.has("repetitionsPerSet"))
            }
        }
        val saved = (repo.save(revision, null, draft.toWriteRequest()) as RoutineSave.Success).routine
        assertEquals(7L, saved.routineId)
        assertEquals(itemId, saved.items.first().routineItemId)
        assertEquals(name, saved.name)
    }

    @Test fun updateSendsCurrentRevisionAndRetainsOnlyExistingItemIds() = runBlocking {
        val source = RoutineListing.Personal(RoutineResponseMapper.personal(body(7, 4)))
        val draft = RoutineDraft.from(source).copy(name = "수정").add(ExerciseType.PLANK)
            .update(2, target = "15", sets = "2", rest = "3")
            .move(2, -1)
        val repo = repository { url ->
            assertEquals("/api/v1/routines/7", url.file)
            connection(url, 200, body(7, 5, draft.name, listOf(
                entry(1, ExerciseType.PLANK, 15000, 2, 3000, id = 2),
                entry(2, ExerciseType.SQUAT, 8, 2, 0, id = 1)
            ))) { method, json ->
                assertEquals("PUT", method)
                assertEquals(4L, json["expectedRevision"].asLong)
                val items = json["items"].asJsonArray.map { it.asJsonObject }
                assertFalse(items.first().has("routineItemId"))
                assertEquals(itemId, items.last()["routineItemId"].asString)
            }
        }
        val saved = (repo.save(revision, 7, draft.toWriteRequest()) as RoutineSave.Success).routine
        assertEquals(5L, saved.revision)
        assertEquals(draft.name, saved.name)
    }

    @Test fun onlyExpectedStatusAndWellFormedMatchingResponseConfirmWrite() = runBlocking {
        val create = draft().toWriteRequest()
        val cases = listOf(
            Triple(401, "", RoutineSaveProblem.UNAUTHENTICATED),
            Triple(400, "", RoutineSaveProblem.REJECTED),
            Triple(403, "", RoutineSaveProblem.REJECTED),
            Triple(409, "", RoutineSaveProblem.REJECTED),
            Triple(503, "", RoutineSaveProblem.OUTCOME_UNKNOWN),
            Triple(302, "", RoutineSaveProblem.OUTCOME_UNKNOWN),
            Triple(201, "{}", RoutineSaveProblem.OUTCOME_UNKNOWN),
            Triple(200, body(7, 0), RoutineSaveProblem.OUTCOME_UNKNOWN)
        )
        for ((status, payload, problem) in cases) {
            val result = repository { connection(it, status, payload) }.save(revision, null, create)
            assertEquals("HTTP $status", RoutineSave.Failure(problem), result)
        }
        assertEquals(RoutineSave.Failure(RoutineSaveProblem.OUTCOME_UNKNOWN),
            repository { throw IOException() }.save(revision, null, create))
        val edit = RoutineDraft.from(RoutineListing.Personal(RoutineResponseMapper.personal(body(7, 4))))
            .copy(name = "수정")
        val conflict = repository { connection(it, 409, "") }.save(revision, 7, edit.toWriteRequest())
        assertEquals(RoutineSave.Failure(RoutineSaveProblem.CONFLICT), conflict)
        val wrongId = repository { connection(it, 200, body(8, 5)) }.save(revision, 7, edit.toWriteRequest())
        assertEquals(RoutineSave.Failure(RoutineSaveProblem.OUTCOME_UNKNOWN), wrongId)
    }

    @Test fun staleAccountCannotSendWriteOrApplyAnEarlierResponse() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val repo = repository { url ->
            connection(url, 201, body(7, 0)) { _, _ ->
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            }
        }
        val request = draft().toWriteRequest()
        val pending = async(start = CoroutineStart.UNDISPATCHED) { repo.save(revision, null, request) }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertTrue(session.clearIfCurrent(requireNotNull(session.logoutContext())))
            session.activate(TokenResponse("new-access", "new-refresh", "Bearer"))
            val stale = repository { error("An old auth revision must not open a connection") }
            assertEquals(RoutineSave.Failure(RoutineSaveProblem.UNAUTHENTICATED), stale.save(revision, null, request))
        } finally {
            release.countDown()
        }
        assertEquals(RoutineSave.Failure(RoutineSaveProblem.UNAUTHENTICATED), pending.await())
    }

    @Test fun copyUsesNameAndSourceRevisionAndAcceptsOnlyMatchingProvenance() = runBlocking {
        val original = RoutineResponseMapper.personal(body(7, 4))
        val source = RoutineTemplate.create(9, 5, "기본 루틴", original.items)
        val name = "새 복사본"
        val savedBody = body(21, 0, name).trimEnd().dropLast(1) +
            ""","sourceTemplateId":9,"sourceTemplateRevision":5}"""
        val repo = repository { url ->
            assertEquals("/api/v1/routine-templates/9/copies", url.file)
            connection(url, 201, savedBody) { method, json ->
                assertEquals("POST", method)
                assertEquals(setOf("name", "sourceRevision"), json.keySet())
                assertEquals(name, json["name"].asString)
                assertEquals(5L, json["sourceRevision"].asLong)
            }
        }
        val saved = (repo.copyTemplate(revision, source, name) as RoutineSave.Success).routine
        assertEquals(21L, saved.routineId)
        assertEquals(RoutineTemplateOrigin(9, 5), saved.sourceTemplate)

        val mismatched = repository { connection(it, 201, savedBody.replace("Revision\":5", "Revision\":4")) }
        assertEquals(RoutineSave.Failure(RoutineSaveProblem.OUTCOME_UNKNOWN), mismatched.copyTemplate(revision, source, name))
        val conflict = repository { connection(it, 409, "") }
        assertEquals(RoutineSave.Failure(RoutineSaveProblem.CONFLICT), conflict.copyTemplate(revision, source, name))
    }

    @Test fun deleteUsesBodylessRequestAndDistinguishesServerConflicts() = runBlocking {
        val routine = RoutineResponseMapper.personal(body(7, 4))
        val cases = listOf(
            Triple(204, "", RoutineDelete.DELETED),
            Triple(401, "", RoutineDelete.UNAUTHENTICATED),
            Triple(404, "", RoutineDelete.NOT_FOUND),
            Triple(409, """{"code":"ROUTINE_REVISION_CONFLICT"}""", RoutineDelete.CONFLICT),
            Triple(409, """{"code":"ROUTINE_HAS_ACTIVE_EXECUTION"}""", RoutineDelete.IN_USE),
            Triple(409, """{"code":"UNKNOWN_CONFLICT"}""", RoutineDelete.REJECTED),
            Triple(409, "broken JSON", RoutineDelete.REJECTED),
            Triple(200, "{}", RoutineDelete.OUTCOME_UNKNOWN),
            Triple(503, "", RoutineDelete.OUTCOME_UNKNOWN)
        )
        for ((status, response, expected) in cases) {
            val repo = repository { url ->
                assertEquals("/api/v1/routines/7?expectedRevision=4", url.file)
                connection(url, status, response) { method, _ -> assertEquals("DELETE", method) }
            }
            assertEquals("HTTP $status", expected, repo.delete(revision, routine))
        }
        val offline = repository { throw IOException() }
        assertEquals(RoutineDelete.OUTCOME_UNKNOWN, offline.delete(revision, routine))
    }

    @Test fun staleAccountCannotCopyOrDeleteARoutine() = runBlocking {
        val routine = RoutineResponseMapper.personal(body(7, 4))
        val source = RoutineTemplate.create(9, 5, "기본 루틴", routine.items)
        val repo = repository { error("An old auth revision must not open a connection") }
        session.activate(TokenResponse("new-access", "new-refresh", "Bearer"))
        assertEquals(RoutineDelete.UNAUTHENTICATED, repo.delete(revision, routine))
        assertEquals(RoutineSave.Failure(RoutineSaveProblem.UNAUTHENTICATED),
            repo.copyTemplate(revision, source, "복사"))
    }

    private fun draft() = RoutineDraft(name = "루틴").add(ExerciseType.SQUAT).update(1, "8", "2", "0")

    private fun repository(connect: (URL) -> HttpURLConnection) =
        RoutineRepository(RoutineApi("https://example.test", connect), session)

    private fun connection(
        url: URL, status: Int, body: String,
        inspect: (String, com.google.gson.JsonObject) -> Unit = { _, _ -> }
    ) = object : HttpURLConnection(url) {
        private val output = ByteArrayOutputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getOutputStream() = output
        override fun getResponseCode(): Int {
            assertEquals("https", url.protocol)
            assertEquals("Bearer access", getRequestProperty("Authorization"))
            if (requestMethod == "DELETE") {
                assertFalse(doOutput)
                assertNull(getRequestProperty("Content-Type"))
                assertEquals(0, output.size())
            } else {
                assertEquals("application/json; charset=UTF-8", getRequestProperty("Content-Type"))
            }
            assertFalse(instanceFollowRedirects)
            assertEquals(15_000, connectTimeout)
            assertEquals(15_000, readTimeout)
            val requestBody = if (doOutput) JsonParser.parseString(output.toString("UTF-8")).asJsonObject
                else com.google.gson.JsonObject()
            inspect(requestMethod, requestBody)
            return status
        }
        override fun getInputStream(): ByteArrayInputStream {
            check(requestMethod != "DELETE")
            return ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        }
        override fun getErrorStream() = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
    }

    private fun body(id: Long, revision: Long, name: String = "루틴", items: List<String> =
        listOf(entry(1, ExerciseType.SQUAT, 8, 2, 0))) =
        """{"routineId":$id,"revision":$revision,"name":${com.google.gson.JsonPrimitive(name)},
            "items":${items.joinToString(",", "[", "]")},"createdAt":"2026-11-11T00:00:00Z","updatedAt":"2026-11-11T00:00:00Z"}"""

    private fun entry(position: Int, type: ExerciseType, target: Long, sets: Int, rest: Long, id: Int = position): String {
        val field = if (type == ExerciseType.PLANK) "holdDurationMsPerSet" else "repetitionsPerSet"
        return """{"routineItemId":"00000000-0000-0000-0000-00000000000$id","position":$position,
            "exerciseType":"$type","goal":{"setCount":$sets,"$field":$target},"restAfterMs":$rest}"""
    }
}
