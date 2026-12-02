package com.scare.app.data.remote

import com.google.gson.*
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.scare.app.analysis.common.CameraView

data class AiFeedbackConsent(val enabled: Boolean, val generation: Long, val policyVersion: String,
    val available: Boolean, val model: String)
data class AiFeedbackMessage(val kind: String, val message: String, val evidenceIds: List<String> = emptyList())
data class CoachEvidence(val id: String, val repetition: Int?, val sample: String,
    val metric: String, val observed: Double?, val minimumObserved: Double?, val maximumObserved: Double?, val status: String,
    val criterionScore: Double? = null, val referenceMinDeg: Double? = null, val referenceMaxDeg: Double? = null)
data class CoachSetScore(val number: Int, val repetitions: Int, val evaluated: Int,
    val holdMs: Long?, val score: Double?, val evaluatedNumbers: Set<Int>, val evidence: List<CoachEvidence>,
    val repetitionScores: Map<Int, Double> = emptyMap(),
    val cameraViews: Map<Int, CameraView> = emptyMap(), val cameraView: CameraView? = null)
data class CameraViewScore(val view: CameraView, val evaluated: Int, val score: Double)
data class AiFeedbackEvaluation(val recordId: Long, val status: String, val aiStatus: String,
    val summary: String, val feedback: List<AiFeedbackMessage>, val model: String?, val pilotScore: Int?,
    val sets: List<CoachSetScore> = emptyList(), val rubricVersion: String? = null, val promptVersion: String? = null,
    val viewScores: List<CameraViewScore> = emptyList()) {
    val pending: Boolean get() = status in setOf("QUEUED", "RUNNING")
}

class AiFeedbackApi(private val users: UserApiTransport, private val records: ApiTransport, private val includeAnalysis: Boolean = false) {
    fun consent(token: String) = users.getAiConsent(token)
    fun consent(token: String, enabled: Boolean, version: String) = users.putAiConsent(token,
        JsonObject().apply { addProperty("enabled", enabled); addProperty("policyVersion", version) }.toString())
    fun evaluation(token: String, id: Long, generate: Boolean) = records.execute(if (generate) "POST" else "GET",
        "/api/v1/exercise-records/$id/pose-evaluation" +
            if (includeAnalysis && !generate) "?includeAnalysis=true" else "", token, null, if (generate) "{}" else null)
    fun parseConsent(body: String): AiFeedbackConsent {
        val o = json(body)
        return AiFeedbackConsent(o.boolean("enabled"), o.long("generation").also { require(it >= 0) },
            o.string("policyVersion").also { require(it.length in 1..80) }, o.boolean("available"),
            o.string("model").also { require(it.length in 1..80) })
    }
    fun parseEvaluation(body: String, expectedId: Long): AiFeedbackEvaluation {
        val o = json(body)
        val id = o.long("recordId").also { require(it == expectedId && it > 0) }
        val status = o.string("evaluationStatus").also { require(it in setOf("QUEUED", "RUNNING", "READY", "FAILED",
            "CANCELLED", "CONSENT_REQUIRED", "CONFIGURATION_REQUIRED", "INSUFFICIENT_MEASUREMENTS", "NOT_APPLICABLE", "AWAITING_RULE_APPROVAL")) }
        val aiStatus = o.string("aiStatus").also { require(it.length <= 80) }
        val summary = o.string("summary").also { require(it.length <= 1000) }
        val rows = requireNotNull(o.get("feedback")).also { require(it.isJsonArray && it.asJsonArray.size() <= 30) }
        val messages = rows.asJsonArray.map {
            val row = it.asJsonObject
            AiFeedbackMessage(row.string("kind").also { kind -> require(kind in setOf("COACHING", "STRENGTH", "IMPROVEMENT", "NEXT_ACTION")) },
                row.string("message").also { text -> require(text.isNotBlank() && text.length <= 1400) },
                row.array("evidenceIds", 10).map { it.asString.also { id -> require(id.length in 1..100) } })
        }
        if (aiStatus == "READY") require(messages.isNotEmpty())
        val score = if (o.get("approval")?.takeUnless { it.isJsonNull }?.asString == "UNAPPROVED_PILOT" && o.has("score") && !o.get("score").isJsonNull)
            o.long("score").also { require(it in 0..100) }.toInt() else null
        val sets = o.array("sets", 100).map { element ->
            val set = element.asJsonObject
            val number = set.long("setNumber").also { require(it in 1..100) }.toInt()
            val reps = set.long("acceptedRepetitions").also { require(it in 0..2000) }.toInt()
            val evaluated = set.long("evaluatedRepetitions").also { require(it in 0..reps.toLong()) }.toInt()
            val evidence = set.array("evidence", 8000).map { value ->
                val row = value.asJsonObject
                val range = row.get("observedRangeDeg")?.takeUnless { it.isJsonNull }?.asJsonObject
                CoachEvidence(row.string("evidenceId"), row.optionalLong("repetitionNumber")?.also { require(it in 1..reps.toLong()) }?.toInt(),
                    row.string("sample"), row.string("metric"), row.decimal("observedDeg"),
                    range?.decimal("min"), range?.decimal("max"), row.string("status"), row.decimal("score"),
                    row.decimal("referenceMinDeg"), row.decimal("referenceMaxDeg"))
            }
            val evaluatedNumbers = set.array("evaluatedRepetitionNumbers", 2000)
                .map { it.asInt.also { n -> require(n in 1..reps) } }.toSet()
            val repetitionScores = set.array("repetitionScores", evaluated).associate { value ->
                val entry = value.asJsonObject
                val repetition = entry.long("repetitionNumber").also { require(it in 1..reps.toLong()) }.toInt()
                require(repetition in evaluatedNumbers)
                repetition to requireNotNull(entry.decimal("score")).also { require(it in 0.0..100.000001) }
            }
            val cameraViews = set.get("cameraViews")?.takeUnless { it.isJsonNull }?.asJsonObject?.entrySet()
                .orEmpty().associate { (key, value) ->
                    key.toInt().also { require(it in 1..reps) } to CameraView.valueOf(value.asString)
                }
            CoachSetScore(number, reps, evaluated, set.optionalLong("acceptedHoldMs"), set.decimal("score"),
                evaluatedNumbers, evidence, repetitionScores, cameraViews,
                set.get("cameraView")?.takeUnless { it.isJsonNull }?.asString?.let(CameraView::valueOf))
        }
        val viewScores = o.array("viewScores", 2).map { value ->
            val row = value.asJsonObject
            CameraViewScore(CameraView.valueOf(row.string("cameraView")),
                row.long("evaluated").also { require(it in 1..2000) }.toInt(),
                requireNotNull(row.decimal("score")).also { require(it in 0.0..100.000001) })
        }
        return AiFeedbackEvaluation(id, status, aiStatus, summary, messages,
            o.get("model")?.takeUnless { it.isJsonNull }?.asString?.also { require(it.length <= 80) },
            score, sets, o.get("rubricVersion")?.takeUnless { it.isJsonNull }?.asString,
            o.get("promptVersion")?.takeUnless { it.isJsonNull }?.asString, viewScores)
    }
    fun error(body: String): String? = runCatching { json(body).string("code") }.getOrNull()
    private fun JsonObject.array(key: String, limit: Int): List<JsonElement> =
        get(key)?.takeUnless { it.isJsonNull }?.asJsonArray?.also { require(it.size() <= limit) }?.toList().orEmpty()
    private fun JsonObject.optionalLong(key: String) = get(key)?.takeUnless { it.isJsonNull }?.let { long(key) }
    private fun JsonObject.decimal(key: String) = get(key)?.takeUnless { it.isJsonNull }?.asDouble?.also { require(it.isFinite()) }
    private fun json(body: String): JsonObject {
        val reader = JsonReader(body.reader()).apply { strictness = Strictness.STRICT }
        val element = JsonParser.parseReader(reader)
        require(reader.peek() == JsonToken.END_DOCUMENT && element.isJsonObject)
        return element.asJsonObject
    }
    private fun JsonObject.string(key: String): String = requireNotNull(get(key)).also {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
    }.asString
    private fun JsonObject.boolean(key: String): Boolean = requireNotNull(get(key)).also {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean)
    }.asBoolean
    private fun JsonObject.long(key: String): Long = requireNotNull(get(key)).also {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isNumber)
    }.asBigDecimal.longValueExact()
}
