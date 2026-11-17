package com.scare.app.data.repository

import com.google.gson.JsonObject
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.ApiResponse
import com.scare.app.data.remote.RoutineApi
import com.scare.app.data.remote.RoutineResource
import com.scare.app.data.remote.RoutineResponseMapper
import com.scare.app.data.remote.RoutineWriteRequest
import com.scare.app.routine.RoutineDefinition
import com.scare.app.routine.RoutineTemplate
import com.scare.app.routine.RoutineTemplateOrigin
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class RoutineReadProblem { UNAUTHENTICATED, NETWORK, SERVER, REJECTED, INVALID_RESPONSE, UNAVAILABLE, PAGE_LIMIT, TIME_LIMIT }

internal sealed interface RoutineRead<out T> {
    data class Success<T>(val value: T) : RoutineRead<T>
    data class Failure(val problem: RoutineReadProblem) : RoutineRead<Nothing>
}

internal enum class RoutineSaveProblem { UNAUTHENTICATED, UNAVAILABLE, REJECTED, CONFLICT, OUTCOME_UNKNOWN }

internal sealed interface RoutineSave {
    data class Success(val routine: RoutineDefinition) : RoutineSave
    data class Failure(val problem: RoutineSaveProblem) : RoutineSave
}

internal enum class RoutineDelete {
    DELETED, UNAUTHENTICATED, UNAVAILABLE, REJECTED, CONFLICT, IN_USE, NOT_FOUND, OUTCOME_UNKNOWN
}

class RoutineRepository internal constructor(
    private val api: RoutineApi?,
    private val session: InMemoryAuthSession,
    private val listTimeoutMs: Long = 45_000
) {
    private companion object {
        const val PAGE_SIZE = 20
        const val MAX_PAGES = 25
    }
    val authContextRevision get() = session.authContextRevision

    internal suspend fun personal(revision: Long): RoutineRead<List<RoutineDefinition>> =
        readList(revision) { client, token ->
            pages(client, token, revision, RoutineResource.PERSONAL, RoutineResponseMapper::personal, RoutineDefinition::routineId)
        }

    internal suspend fun templates(revision: Long): RoutineRead<List<RoutineTemplate>> =
        readList(revision) { client, token ->
            pages(client, token, revision, RoutineResource.TEMPLATE, RoutineResponseMapper::template, RoutineTemplate::templateId)
        }

    internal suspend fun personalDetail(revision: Long, id: Long): RoutineRead<RoutineDefinition> =
        read(revision) { client, token ->
            decode(client.detail(RoutineResource.PERSONAL, id, token)) {
                RoutineResponseMapper.personal(it).also { model -> require(model.routineId == id) }
            }
        }

    internal suspend fun templateDetail(revision: Long, id: Long): RoutineRead<RoutineTemplate> =
        read(revision) { client, token ->
            decode(client.detail(RoutineResource.TEMPLATE, id, token)) {
                RoutineResponseMapper.template(it).also { model -> require(model.templateId == id) }
            }
        }

    internal suspend fun save(
        revision: Long, routineId: Long?, input: RoutineWriteRequest
    ): RoutineSave = writeRoutine(
        revision, expectedStatus = if (routineId == null) 201 else 200,
        conflictPossible = routineId != null,
        matches = { routineId == null || it.routineId == routineId }
    ) { client, token ->
        if (routineId == null) client.create(input, token) else client.update(routineId, input, token)
    }

    internal suspend fun copyTemplate(revision: Long, source: RoutineTemplate, name: String): RoutineSave =
        writeRoutine(revision, expectedStatus = 201, conflictPossible = true,
            matches = { it.sourceTemplate == RoutineTemplateOrigin(source.templateId, source.revision) }
        ) { client, token -> client.copyTemplate(source.templateId, source.revision, name, token) }

    internal suspend fun delete(revision: Long, routine: RoutineDefinition): RoutineDelete = authenticated(
        revision,
        unauthenticated = { RoutineDelete.UNAUTHENTICATED },
        unavailable = { RoutineDelete.UNAVAILABLE },
        networkError = { RoutineDelete.OUTCOME_UNKNOWN }
    ) { client, token ->
        val response = client.delete(routine.routineId, routine.revision, token)
        when (response.status) {
            204 -> RoutineDelete.DELETED
            401 -> RoutineDelete.UNAUTHENTICATED
            404 -> RoutineDelete.NOT_FOUND
            409 -> when (RoutineResponseMapper.errorCode(response.body)) {
                "ROUTINE_REVISION_CONFLICT" -> RoutineDelete.CONFLICT
                "ROUTINE_HAS_ACTIVE_EXECUTION" -> RoutineDelete.IN_USE
                else -> RoutineDelete.REJECTED
            }
            in 400..499 -> RoutineDelete.REJECTED
            else -> RoutineDelete.OUTCOME_UNKNOWN
        }
    }

    private suspend fun writeRoutine(
        revision: Long,
        expectedStatus: Int,
        conflictPossible: Boolean,
        matches: (RoutineDefinition) -> Boolean,
        send: (RoutineApi, String) -> ApiResponse
    ): RoutineSave = authenticated(
        revision,
        unauthenticated = { RoutineSave.Failure(RoutineSaveProblem.UNAUTHENTICATED) },
        unavailable = { RoutineSave.Failure(RoutineSaveProblem.UNAVAILABLE) },
        networkError = { RoutineSave.Failure(RoutineSaveProblem.OUTCOME_UNKNOWN) }
    ) { client, token ->
        val response = send(client, token)
        when (response.status) {
            expectedStatus -> {
                val routine = try {
                    RoutineResponseMapper.personal(response.body).takeIf(matches)
                } catch (_: RuntimeException) {
                    null
                } catch (_: IOException) {
                    null
                }
                if (routine != null) RoutineSave.Success(routine)
                else RoutineSave.Failure(RoutineSaveProblem.OUTCOME_UNKNOWN)
            }
            401 -> RoutineSave.Failure(RoutineSaveProblem.UNAUTHENTICATED)
            409 -> RoutineSave.Failure(if (conflictPossible) RoutineSaveProblem.CONFLICT else RoutineSaveProblem.REJECTED)
            in 400..499 -> RoutineSave.Failure(RoutineSaveProblem.REJECTED)
            else -> RoutineSave.Failure(RoutineSaveProblem.OUTCOME_UNKNOWN)
        }
    }

    private suspend fun <T> readList(
        revision: Long, request: suspend (RoutineApi, String) -> RoutineRead<T>
    ): RoutineRead<T> {
        val result = withTimeoutOrNull(listTimeoutMs) { read(revision, request) }
        if (revision != authContextRevision.value) return failure(RoutineReadProblem.UNAUTHENTICATED)
        return result ?: failure(RoutineReadProblem.TIME_LIMIT)
    }

    private suspend fun <T> read(
        revision: Long, request: suspend (RoutineApi, String) -> RoutineRead<T>
    ): RoutineRead<T> = authenticated(
        revision,
        unauthenticated = { failure(RoutineReadProblem.UNAUTHENTICATED) },
        unavailable = { failure(RoutineReadProblem.UNAVAILABLE) },
        networkError = { failure(RoutineReadProblem.NETWORK) },
        request = request
    )

    private suspend fun <T> authenticated(
        revision: Long,
        unauthenticated: () -> T,
        unavailable: () -> T,
        networkError: () -> T,
        request: suspend (RoutineApi, String) -> T
    ): T = withContext(Dispatchers.IO) {
        val token = synchronized(session) {
            session.accessToken()?.takeIf { revision == authContextRevision.value }
        } ?: return@withContext unauthenticated()
        val client = api ?: return@withContext unavailable()
        val result = try {
            request(client, token)
        } catch (_: IOException) {
            networkError()
        }
        ensureActive()
        val isCurrentAccount = synchronized(session) {
            revision == authContextRevision.value && token == session.accessToken()
        }
        if (isCurrentAccount) result else unauthenticated()
    }

    private suspend fun <T> pages(
        api: RoutineApi, token: String, revision: Long, resource: RoutineResource,
        map: (JsonObject) -> T, id: (T) -> Long
    ): RoutineRead<List<T>> {
        val results = mutableListOf<T>()
        val seen = mutableSetOf<Long>()
        val size = PAGE_SIZE
        var page = 0
        var total: Long? = null
        while (true) {
            kotlin.coroutines.coroutineContext.ensureActive()
            if (revision != authContextRevision.value) return failure(RoutineReadProblem.UNAUTHENTICATED)
            when (val read = decode(listPage(api, resource, page, token)) { RoutineResponseMapper.page(it, map) }) {
                is RoutineRead.Failure -> return read
                is RoutineRead.Success -> {
                    val data = read.value
                    val remaining = data.totalElements - page.toLong() * size
                    val expectedPages = if (data.totalElements > 0) (data.totalElements - 1) / size + 1 else 0
                    if (data.page != page || data.size != size || data.totalElements < 0 ||
                        data.totalPages.toLong() != expectedPages || remaining < 0 ||
                        data.content.size.toLong() != minOf(size.toLong(), remaining) ||
                        total?.let { it != data.totalElements } == true || data.content.any { !seen.add(id(it)) }
                    ) return failure(RoutineReadProblem.INVALID_RESPONSE)
                    if (data.totalPages > MAX_PAGES) return failure(RoutineReadProblem.PAGE_LIMIT)
                    total = data.totalElements
                    results.addAll(data.content)
                    if (++page >= data.totalPages) return RoutineRead.Success(results.toList())
                }
            }
        }
    }

    // Cancellation releases the caller even if the socket is still waiting for a response.
    private suspend fun listPage(
        api: RoutineApi, resource: RoutineResource, page: Int, token: String
    ): ApiResponse = suspendCancellableCoroutine { continuation ->
        Dispatchers.IO.dispatch(continuation.context) {
            if (continuation.isActive) {
                continuation.resumeWith(runCatching {
                    api.list(resource, page, PAGE_SIZE, token) {
                        continuation.isActive
                    }
                })
            }
        }
    }

    private fun <T> decode(response: ApiResponse, map: (String) -> T): RoutineRead<T> =
        when (response.status) {
            200 -> try {
                RoutineRead.Success(map(response.body))
            } catch (_: RuntimeException) {
                failure(RoutineReadProblem.INVALID_RESPONSE)
            } catch (_: IOException) {
                failure(RoutineReadProblem.INVALID_RESPONSE)
            }
            401 -> failure(RoutineReadProblem.UNAUTHENTICATED)
            in 500..599 -> failure(RoutineReadProblem.SERVER)
            else -> failure(RoutineReadProblem.REJECTED)
        }

    private fun failure(problem: RoutineReadProblem) = RoutineRead.Failure(problem)
}
