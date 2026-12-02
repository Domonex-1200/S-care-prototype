package com.scare.app.data.remote

import com.google.gson.GsonBuilder
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Explicit parsing avoids missing primitive fields silently becoming zero/success. */
class ExerciseRecordApi(private val transport: ApiTransport, private val includePoseTrend: Boolean = false) {
    private val gson = GsonBuilder().serializeNulls().create()
    internal fun create(token: String, candidateId: String, request: ExerciseRecordCreateRequest): ApiResponse {
        val body = gson.toJsonTree(request).asJsonObject
        if (request.poseViewMeasurements == null) body.remove("poseViewMeasurements")
        return transport.execute("POST", "/api/v1/exercise-records", token, candidateId, gson.toJson(body))
    }
    internal fun list(token: String, page: Int, size: Int): ApiResponse =
        transport.execute("GET", "/api/v1/exercise-records?page=$page&size=$size" +
            if (includePoseTrend) "&includePoseTrend=true" else "", token, null, null)
    internal fun detail(token: String, id: Long): ApiResponse =
        transport.execute("GET", "/api/v1/exercise-records/$id", token, null, null)

    internal fun record(body: String): ExerciseRecordResponse = record(JsonParser.parseString(body).asJsonObject)
    private fun record(o: JsonObject) = ExerciseRecordResponse(
        o.number("recordId"), o.string("exerciseType"), o.string("startedAt"), o.string("endedAt"),
        o.number("durationMs"), o.optionalNumber("repetitionCount")?.let(Math::toIntExact),
        o.optionalNumber("holdDurationMs"), o.optionalNumber("score")?.let(Math::toIntExact),
        o.feedbackCodes(),
        o.string("createdAt"),
        o.get("sessionDetails")?.takeUnless { it.isJsonNull }?.let {
            require(it.isJsonObject)
            Gson().fromJson(it, ExerciseSessionDetailsDto::class.java)
        },
        o.get("poseMeasurements")?.takeUnless { it.isJsonNull }?.let {
            require(it.isJsonObject)
            it.asJsonObject.deepCopy()
        }, o.get("poseTrend")?.takeUnless { it.isJsonNull }?.asJsonObject?.let { trend ->
            PoseTrend(trend.string("rubricVersion").also { require(it.isNotBlank() && it.length <= 80) },
                trend.number("score").also { require(it in 0..100) }.toInt())
        })
    internal fun page(body: String): ExerciseRecordPageResponse {
        val o = JsonParser.parseString(body).asJsonObject
        return ExerciseRecordPageResponse(o.getAsJsonArray("content").map { record(it.asJsonObject) },
            Math.toIntExact(o.number("page")), Math.toIntExact(o.number("size")), o.number("totalElements"),
            Math.toIntExact(o.number("totalPages")))
    }
    internal fun error(body: String): ApiErrorResponse? = runCatching {
        ApiErrorResponse(JsonParser.parseString(body).asJsonObject.string("code"))
    }.getOrNull()
    private fun JsonObject.feedbackCodes(): List<String>? {
        val codes = get("feedbackCodes") ?: return null
        if (codes.isJsonNull) return null
        require(codes.isJsonArray)
        return codes.asJsonArray.map {
            require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
            it.asString
        }
    }
    private fun JsonObject.string(key: String): String {
        val v = requireNotNull(get(key))
        require(v.isJsonPrimitive && v.asJsonPrimitive.isString)
        return v.asString
    }
    private fun JsonObject.number(key: String): Long {
        val v = requireNotNull(get(key))
        require(v.isJsonPrimitive && v.asJsonPrimitive.isNumber)
        return v.asBigDecimal.longValueExact()
    }
    private fun JsonObject.optionalNumber(key: String): Long? {
        require(has(key))
        return if (get(key).isJsonNull) null else number(key)
    }
}
