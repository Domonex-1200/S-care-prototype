package com.scare.app.presentation.routine

import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.RoutineApi
import com.scare.app.data.remote.TokenResponse
import com.scare.app.data.repository.RoutineRead
import com.scare.app.data.repository.RoutineReadProblem
import com.scare.app.data.repository.RoutineRepository
import com.scare.app.routine.RoutineGoal
import com.scare.app.ui.routine.catalogState
import java.io.ByteArrayInputStream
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

class RoutineReadTest {
    private val session = InMemoryAuthSession().apply { activate(TokenResponse("access", "refresh", "Bearer")) }
    private val revision = session.authContextRevision.value

    @Test fun loadsMultiplePagesAndRejectsDuplicateIds() = runBlocking {
        val paths = mutableListOf<String>()
        var lastId = 1L
        val repo = repository { url ->
            paths.add(url.file)
            val first = url.query.startsWith("page=0")
            val ids = if (first) (21L downTo 2L).toList() else listOf(lastId)
            connection(url, page(if (first) 0 else 1, 21, ids.map(::personal)))
        }
        val result = repo.personal(revision) as RoutineRead.Success
        assertEquals(listOf("/api/v1/routines?page=0&size=20", "/api/v1/routines?page=1&size=20"), paths)
        assertEquals((21L downTo 1L).toList(), result.value.map { it.routineId })
        assertTrue(result.value.all { it.revision == 4L })
        lastId = 2
        assertEquals(RoutineRead.Failure(RoutineReadProblem.INVALID_RESPONSE), repo.personal(revision))
    }

    @Test fun detailMapsServerIdsOrderedRepeatedExercisesAndGoals() = runBlocking {
        val repo = repository { url ->
            val body = when (url.path) {
                "/api/v1/routines/7" -> personal(7)
                "/api/v1/routine-templates/9" -> template
                else -> error("Unexpected path")
            }
            connection(url, body)
        }
        val personal = (repo.personalDetail(revision, 7) as RoutineRead.Success).value
        val template = (repo.templateDetail(revision, 9) as RoutineRead.Success).value
        assertEquals(9L, personal.sourceTemplate?.templateId)
        assertEquals(2L, personal.sourceTemplate?.revision)
        assertEquals(9L, template.templateId)
        assertEquals(2L, template.revision)
        assertEquals(listOf("SQUAT", "PLANK", "SQUAT"), personal.items.map { it.exerciseType.name })
        assertEquals((1..3).map(::itemId), personal.items.map { it.routineItemId })
        assertEquals(listOf(2500L, 2500L, 2500L), personal.items.map { it.restAfterMs })
        assertEquals(12, (personal.items.first().goal as RoutineGoal.Repetition).value.repetitionsPerSet)
        assertEquals(15000L, (template.items[1].goal as RoutineGoal.Hold).value.holdDurationMsPerSet)
        assertEquals(listOf(2, 2, 2), template.items.map { it.goal.setCount })
    }

    @Test fun successfulEmptyAndInvalidPageHaveDifferentStates() = runBlocking {
        val repo = repository { url ->
            assertEquals("/api/v1/routine-templates?page=0&size=20", url.file)
            connection(url, page(0, 0, emptyList()))
        }
        val templates = repo.templates(revision)
        val emptyPersonal = RoutineRead.Success(emptyList<com.scare.app.routine.RoutineDefinition>())
        assertEquals(RoutineCatalog.Empty, catalogState(templates, emptyPersonal))
        for (body in listOf("not JSON", "{}", page(1, 0, emptyList()), page(0, 21, emptyList()))) {
            val result = repository { connection(it, body) }.templates(revision)
            assertEquals(RoutineCatalog.Groups(result, emptyPersonal), catalogState(result, emptyPersonal))
        }
    }

    @Test fun authNetworkAndServerFailuresRemainDistinct() = runBlocking {
        assertEquals(RoutineRead.Failure(RoutineReadProblem.UNAUTHENTICATED),
            repository { connection(it, status = 401) }.personal(revision))
        assertEquals(RoutineRead.Failure(RoutineReadProblem.SERVER),
            repository { connection(it, status = 503) }.personal(revision))
        assertEquals(RoutineRead.Failure(RoutineReadProblem.NETWORK),
            repository { throw IOException() }.personal(revision))
    }

    @Test fun lateResponseAfterLogoutAndNewLoginCannotReturnPreviousData() = runBlocking {
        val entered = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val repo = repository { url ->
            entered.countDown()
            check(proceed.await(5, TimeUnit.SECONDS))
            connection(url, personal(7))
        }
        val pending = async(start = CoroutineStart.UNDISPATCHED) { repo.personalDetail(revision, 7) }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertTrue(session.clearIfCurrent(requireNotNull(session.logoutContext())))
            assertEquals(RoutineRead.Failure(RoutineReadProblem.UNAUTHENTICATED), repo.personal(session.authContextRevision.value))
            session.activate(TokenResponse("new-access", "new-refresh", "Bearer"))
        } finally {
            proceed.countDown()
        }
        assertEquals(RoutineRead.Failure(RoutineReadProblem.UNAUTHENTICATED), pending.await())
    }

    @Test fun catalogKeepsEitherSuccessfulGroupAndDistinguishesBothFailures() {
        val personal = RoutineRead.Success(listOf(com.scare.app.data.remote.RoutineResponseMapper.personal(personal(7))))
        val templates = RoutineRead.Success(listOf(com.scare.app.data.remote.RoutineResponseMapper.template(template)))
        val network = RoutineRead.Failure(RoutineReadProblem.NETWORK)
        val server = RoutineRead.Failure(RoutineReadProblem.SERVER)
        assertEquals(RoutineCatalog.Groups(network, personal), catalogState(network, personal))
        assertEquals(RoutineCatalog.Groups(templates, server), catalogState(templates, server))
        assertEquals(RoutineCatalog.Groups(network, server), catalogState(network, server))
        assertEquals(RoutineCatalog.Groups(null, personal), catalogState(null, personal))
        assertEquals(RoutineCatalog.Content(templates.value, personal.value), catalogState(templates, personal))
        val unauthorized = RoutineRead.Failure(RoutineReadProblem.UNAUTHENTICATED)
        assertEquals(RoutineCatalog.Unauthenticated, catalogState(unauthorized, personal))
        assertEquals(RoutineCatalog.Unauthenticated, catalogState(templates, unauthorized))
    }

    @Test fun rejectsOversizedCatalogBeforeFetchingNextPage() = runBlocking {
        var requests = 0
        val repo = repository { url ->
            requests++
            connection(url, page(0, 501, (1L..20L).map(::personal)))
        }
        val result = repo.personal(revision)
        assertEquals(1, requests)
        assertEquals(RoutineRead.Failure(RoutineReadProblem.PAGE_LIMIT), result)
        assertTrue(catalogState(RoutineRead.Success(emptyList()), result) is RoutineCatalog.Groups)
    }

    @Test fun catalogDeadlineReturnsWhileAnHttpResponseIsStillPending() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val repo = RoutineRepository(RoutineApi("https://example.test") { url ->
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            connection(url, page(0, 0, emptyList()))
        }, session, listTimeoutMs = 250)
        try {
            val result = repo.personal(revision)
            assertEquals(0L, entered.count)
            assertEquals(RoutineRead.Failure(RoutineReadProblem.TIME_LIMIT), result)
            assertTrue(catalogState(RoutineRead.Success(emptyList()), result) is RoutineCatalog.Groups)
        } finally {
            release.countDown()
        }
    }

    private fun repository(connect: (URL) -> HttpURLConnection) =
        RoutineRepository(RoutineApi("https://example.test", connect), session)

    private fun connection(url: URL, body: String = "", status: Int = 200) = object : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int {
            assertEquals("GET", requestMethod)
            assertEquals("Bearer access", getRequestProperty("Authorization"))
            assertFalse(instanceFollowRedirects)
            assertEquals(15_000, connectTimeout)
            assertEquals(15_000, readTimeout)
            return status
        }
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
    }

    private fun page(index: Int, count: Int, content: List<String>) =
        """{"page":$index,"size":20,"totalElements":$count,"totalPages":${(count + 19) / 20},"content":[${content.joinToString(",")}]}"""

    private fun personal(id: Long) =
        """{"routineId":$id,"revision":4,"name":"개인","items":$items,"sourceTemplateId":9,"sourceTemplateRevision":2,
            "createdAt":"2026-11-11T00:00:00Z","updatedAt":"2026-11-11T00:00:00Z"}"""

    private val template get() = """{"templateId":9,"revision":2,"name":"기본","items":$items}"""

    private val items get() = (1..3).joinToString(",", "[", "]") { position ->
        val type = if (position == 2) "PLANK" else "SQUAT"
        val goal = if (position == 2) """"holdDurationMsPerSet":15000""" else """"repetitionsPerSet":12"""
        """{"routineItemId":"${itemId(position)}","position":$position,"exerciseType":"$type",
            "goal":{"setCount":2,$goal},"restAfterMs":2500}"""
    }

    private fun itemId(position: Int) = "00000000-0000-0000-0000-00000000000$position"
}
