package com.scare.app.data.remote

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.scare.app.routine.RoutineGoal
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

internal enum class RoutineResource(val path: String) {
    PERSONAL("/api/v1/routines"),
    TEMPLATE("/api/v1/routine-templates")
}

internal class RoutineWriteRequest(
    val name: String,
    val expectedRevision: Long?,
    val items: List<Item>
) {
    class Item(val routineItemId: String?, val goal: RoutineGoal, val restAfterMs: Long)

    fun json(): String = JsonObject().apply {
        addProperty("name", name)
        expectedRevision?.let { addProperty("expectedRevision", it) }
        add("items", JsonArray().apply {
            items.forEach { item ->
                add(JsonObject().apply {
                    item.routineItemId?.let { addProperty("routineItemId", it) }
                    addProperty("exerciseType", item.goal.exerciseType.name)
                    addProperty("restAfterMs", item.restAfterMs)
                    add("goal", JsonObject().apply {
                        addProperty("setCount", item.goal.setCount)
                        when (val goal = item.goal) {
                            is RoutineGoal.Repetition -> addProperty("repetitionsPerSet", goal.value.repetitionsPerSet)
                            is RoutineGoal.Hold -> addProperty("holdDurationMsPerSet", goal.value.holdDurationMsPerSet)
                        }
                    })
                })
            }
        })
    }.toString()
}

/** Only fixed routine routes. Credentials are never forwarded to another host. */
internal class RoutineApi private constructor(
    baseUrl: String,
    private val connect: (URL) -> HttpURLConnection,
    allowLocalHttp: Boolean
) {
    constructor(baseUrl: String, connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) :
        this(baseUrl, connect, false)
    constructor(baseUrl: String, allowLocalHttp: Boolean) :
        this(baseUrl, { it.openConnection() as HttpURLConnection }, allowLocalHttp)
    var authenticate: ((String, (String) -> ApiResponse) -> ApiResponse)? = null
    private val base = backendUri(baseUrl, allowLocalHttp)

    fun list(resource: RoutineResource, page: Int, size: Int, token: String, isActive: () -> Boolean): ApiResponse {
        require(page >= 0 && size in 1..100)
        return request("GET", "${resource.path}?page=$page&size=$size", token, isActive = isActive)
    }

    fun detail(resource: RoutineResource, id: Long, token: String): ApiResponse {
        require(id > 0)
        return request("GET", "${resource.path}/$id", token)
    }

    fun create(input: RoutineWriteRequest, token: String): ApiResponse {
        require(input.expectedRevision == null)
        return request("POST", RoutineResource.PERSONAL.path, token, input.json())
    }

    fun update(id: Long, input: RoutineWriteRequest, token: String): ApiResponse {
        require(id > 0 && input.expectedRevision != null && input.expectedRevision >= 0)
        return request("PUT", "${RoutineResource.PERSONAL.path}/$id", token, input.json())
    }

    fun copyTemplate(templateId: Long, sourceRevision: Long, name: String, token: String): ApiResponse {
        require(templateId > 0 && sourceRevision >= 0)
        val body = JsonObject().apply {
            addProperty("name", name)
            addProperty("sourceRevision", sourceRevision)
        }
        return request("POST", "${RoutineResource.TEMPLATE.path}/$templateId/copies", token, body.toString())
    }

    fun delete(id: Long, expectedRevision: Long, token: String): ApiResponse {
        require(id > 0 && expectedRevision >= 0)
        return request("DELETE", "${RoutineResource.PERSONAL.path}/$id?expectedRevision=$expectedRevision", token)
    }

    private fun request(
        method: String,
        path: String,
        token: String,
        requestBody: String? = null,
        isActive: () -> Boolean = { true }
    ): ApiResponse = authenticate?.invoke(token) { fresh -> requestOnce(method, path, fresh, requestBody, isActive) }
        ?: requestOnce(method, path, token, requestBody, isActive)

    private fun requestOnce(method: String, path: String, token: String, requestBody: String?, isActive: () -> Boolean): ApiResponse {
        require(token.isNotBlank() && token.none { it == '\r' || it == '\n' })
        val connection = connect(base.resolve(path).toURL())
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (requestBody != null) {
                val bytes = requestBody.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val stream = when {
                method == "DELETE" -> if (status == 409) connection.errorStream else null
                status == (if (method == "POST") 201 else 200) -> connection.inputStream
                status == 401 -> connection.errorStream
                status == 401 -> connection.errorStream
                else -> null
            }
            val body = stream?.use { input ->
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    if (!isActive()) throw java.util.concurrent.CancellationException()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (bytes.size() + count > 2 * 1024 * 1024) throw IOException("Response exceeds limit")
                    bytes.write(buffer, 0, count)
                }
                bytes.toString("UTF-8")
            }.orEmpty()
            return ApiResponse(status, body)
        } finally {
            connection.disconnect()
        }
    }
}
