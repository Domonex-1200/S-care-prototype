package com.scare.app.data.remote

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.routine.RoutineDefinition
import com.scare.app.routine.RoutineGoal
import com.scare.app.routine.RoutineItem
import com.scare.app.routine.RoutineTemplate
import com.scare.app.routine.RoutineTemplateOrigin
import com.scare.app.session.PlankWorkoutGoal
import com.scare.app.session.RepetitionWorkoutGoal
import java.time.Instant

internal data class RoutinePageResponse<T>(
    val content: List<T>, val page: Int, val size: Int, val totalElements: Long, val totalPages: Int
)

internal object RoutineResponseMapper {
    fun <T> page(body: String, map: (JsonObject) -> T): RoutinePageResponse<T> {
        val obj = objectBody(body)
        return RoutinePageResponse(
            obj.getAsJsonArray("content").map { map(it.asJsonObject) },
            obj.integer("page"), obj.integer("size"), obj.long("totalElements"), obj.integer("totalPages")
        )
    }

    fun personal(body: String): RoutineDefinition = personal(objectBody(body))
    fun template(body: String): RoutineTemplate = template(objectBody(body))

    fun errorCode(body: String): String? = runCatching { objectBody(body).string("code") }.getOrNull()

    fun personal(obj: JsonObject): RoutineDefinition {
        val sourceId = obj.optionalLong("sourceTemplateId")
        val sourceRevision = obj.optionalLong("sourceTemplateRevision")
        require((sourceId == null) == (sourceRevision == null))
        Instant.parse(obj.string("createdAt"))
        Instant.parse(obj.string("updatedAt"))
        return RoutineDefinition.create(obj.long("routineId"), obj.long("revision"), obj.string("name"),
            items(obj), sourceId?.let { RoutineTemplateOrigin(it, requireNotNull(sourceRevision)) })
    }

    fun template(obj: JsonObject): RoutineTemplate =
        RoutineTemplate.create(obj.long("templateId"), obj.long("revision"), obj.string("name"), items(obj))

    private fun items(obj: JsonObject): List<RoutineItem> = obj.getAsJsonArray("items").map {
        val item = it.asJsonObject
        val type = ExerciseType.valueOf(item.string("exerciseType"))
        val goal = item.getAsJsonObject("goal")
        val sets = goal.integer("setCount")
        val repetitions = goal.optionalLong("repetitionsPerSet")
        val hold = goal.optionalLong("holdDurationMsPerSet")
        val target = if (type == ExerciseType.PLANK) {
            require(repetitions == null)
            RoutineGoal.Hold(PlankWorkoutGoal(requireNotNull(hold), sets))
        } else {
            require(hold == null)
            RoutineGoal.Repetition(RepetitionWorkoutGoal(type, Math.toIntExact(requireNotNull(repetitions)), sets))
        }
        RoutineItem(item.string("routineItemId"), item.integer("position"), target, item.long("restAfterMs"))
    }

    private fun objectBody(body: String): JsonObject {
        val reader = JsonReader(body.reader()).apply { strictness = Strictness.STRICT }
        val parsed = JsonParser.parseReader(reader)
        require(reader.peek() == JsonToken.END_DOCUMENT)
        return parsed.asJsonObject
    }

    private fun JsonObject.string(key: String): String {
        val value = requireNotNull(get(key))
        require(value.isJsonPrimitive && value.asJsonPrimitive.isString)
        return value.asString
    }

    private fun JsonObject.integer(key: String): Int = Math.toIntExact(long(key))
    private fun JsonObject.long(key: String): Long = exactLong(requireNotNull(get(key)))
    private fun JsonObject.optionalLong(key: String): Long? = get(key)?.takeUnless { it.isJsonNull }?.let(::exactLong)

    private fun exactLong(value: JsonElement): Long {
        require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
        return value.asBigDecimal.longValueExact()
    }
}
