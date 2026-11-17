package com.scare.app.data.mapper

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.session.HoldSetPoseMeasurement
import com.scare.app.session.RepetitionPoseMeasurement

/** Measurement-only JSON for backend handoff. Independent of the exercise record HTTP request. */
internal object PoseMeasurementExport {
    fun repetitions(type: ExerciseType, measurements: List<RepetitionPoseMeasurement>): String? {
        if (measurements.isEmpty()) return null
        val sets = JsonArray()
        measurements.groupBy { it.setNumber }.forEach { (setNumber, repetitions) ->
            sets.add(JsonObject().apply {
                addProperty("setNumber", setNumber)
                add("repetitions", JsonArray().apply {
                    repetitions.forEach { rep ->
                        add(JsonObject().apply {
                            addProperty("repetitionNumber", rep.repetitionNumber)
                            addProperty("side", rep.side?.name)
                            addProperty("incomplete", rep.incomplete)
                            add("start", rep.start?.anglesJson() ?: JsonNull.INSTANCE)
                            add("lowest", rep.deepest?.anglesJson() ?: JsonNull.INSTANCE)
                            add("end", rep.end?.anglesJson() ?: JsonNull.INSTANCE)
                        })
                    }
                })
            })
        }
        return bounded(session(type, "REPETITIONS", sets))
    }

    fun hold(measurements: List<HoldSetPoseMeasurement>): String? {
        if (measurements.isEmpty()) return null
        val sets = JsonArray()
        measurements.forEach { set ->
            sets.add(JsonObject().apply {
                addProperty("setNumber", set.setNumber)
                addProperty("acceptedHoldMs", set.acceptedHoldMs)
                addProperty("measuredFrames", set.measuredFrames)
                add("angleRangesDeg", JsonObject().apply {
                    set.ranges.forEach { (angle, range) ->
                        add(angle.name, JsonObject().apply {
                            addProperty("min", range.minDegrees)
                            addProperty("max", range.maxDegrees)
                        })
                    }
                })
            })
        }
        return bounded(session(ExerciseType.PLANK, "HOLD", sets))
    }

    private fun bounded(json: String): String? = json.takeIf { it.toByteArray(Charsets.UTF_8).size <= 262_144 }

    private fun session(type: ExerciseType, measurementType: String, sets: JsonArray): String =
        JsonObject().apply {
            addProperty("schemaVersion", 1)
            addProperty("exerciseType", type.name)
            addProperty("measurementType", measurementType)
            add("sets", sets)
        }.toString()

    private fun PoseAngleSample.anglesJson() = JsonObject().apply {
        angles.forEach { (angle, degrees) -> addProperty(angle.name, degrees) }
    }
}
