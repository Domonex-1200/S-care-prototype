package com.scare.app.data.repository

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.UserApiTransport
import com.scare.app.data.remote.recordIo
import com.scare.app.data.settings.BodyMeasurement
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException

internal class BodyMeasurementRequestFailed(val status: Int) : IOException()

class BodyMeasurementRepository(private val transport: UserApiTransport, private val session: InMemoryAuthSession) {
    internal suspend fun list(revision: Long): List<BodyMeasurement> =
        parse { JsonParser.parseString(request(revision, "GET", "", 200)).asJsonArray.map { decode(it.asJsonObject) } }
            .also { values -> if (values.map { it.date }.toSet().size != values.size) throw IOException() }

    internal suspend fun save(revision: Long, original: LocalDate?, value: BodyMeasurement): BodyMeasurement {
        val response = if (original == null)
            request(revision, "POST", "", 201, encode(value).toString())
        else request(revision, "PUT", "/$original", 200, encode(value).toString())
        return parse { decode(JsonParser.parseString(response).asJsonObject) }
            .also { if (it.date != value.date) throw IOException() }
    }

    internal suspend fun delete(revision: Long, date: LocalDate) {
        request(revision, "DELETE", "/$date", 204)
    }

    internal suspend fun importExisting(revision: Long, values: List<BodyMeasurement>) {
        for (chunk in values.chunked(200)) {
            val body = JsonObject().apply {
                add("records", JsonArray().apply { chunk.forEach { add(encode(it)) } })
            }
            request(revision, "POST", "/import", 204, body.toString())
        }
    }

    private suspend fun request(revision: Long, method: String, suffix: String, expected: Int, body: String? = null): String =
        recordIo {
            val token = session.accessToken() ?: throw BodyMeasurementRequestFailed(401)
            if (session.authContextRevision.value != revision) throw BodyMeasurementRequestFailed(401)
            val response = try {
                transport.bodyMeasurements(method, suffix, token, body)
            } catch (_: UnsupportedOperationException) {
                throw BodyMeasurementRequestFailed(503)
            }
            if (session.authContextRevision.value != revision) throw BodyMeasurementRequestFailed(401)
            if (response.status != expected) throw BodyMeasurementRequestFailed(response.status)
            response.body
        }

    private inline fun <T> parse(action: () -> T): T = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        throw IOException()
    }

    private fun encode(value: BodyMeasurement) = JsonObject().apply {
        addProperty("date", value.date.toString())
        addProperty("weightKg", value.weight)
        addProperty("muscleKg", value.muscle)
        addProperty("bodyFatPercent", value.fat)
    }

    private fun decode(json: JsonObject): BodyMeasurement {
        fun reading(name: String) = json.get(name)?.takeUnless { it.isJsonNull }?.asDouble
        return BodyMeasurement(LocalDate.parse(json.get("date").asString),
            reading("weightKg"), reading("muscleKg"), reading("bodyFatPercent"))
            .also { require(it.isValid(LocalDate.now(ZoneOffset.UTC).plusDays(1))) }
    }
}
