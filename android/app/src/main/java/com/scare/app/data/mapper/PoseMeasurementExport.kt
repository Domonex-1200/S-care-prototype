package com.scare.app.data.mapper

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.session.HoldSetPoseMeasurement
import com.scare.app.session.RepetitionPoseMeasurement

/** Measurement-only JSON for backend handoff. Independent of the exercise record HTTP request. */
internal object PoseMeasurementExport {
    fun repetitions(type: ExerciseType, measurements: List<RepetitionPoseMeasurement>,
        viewAware: Boolean = false): String? {
        val rows = if (viewAware) measurements else measurements.filter {
            it.cameraView() == null || it.cameraView() == CameraView.SIDE
        }
        if (rows.isEmpty() || viewAware && rows.none { it.cameraView() != null }) return null
        val sets = JsonArray()
        rows.groupBy { it.setNumber }.forEach { (setNumber, repetitions) ->
            sets.add(JsonObject().apply {
                addProperty("setNumber", setNumber)
                add("repetitions", JsonArray().apply {
                    repetitions.forEach { rep ->
                        add(JsonObject().apply {
                            addProperty("repetitionNumber", rep.repetitionNumber)
                            addProperty("side", rep.side?.name)
                            addProperty("incomplete", rep.incomplete)
                            val view = rep.cameraView() ?: CameraView.UNCONFIRMED
                            if (viewAware) addProperty("cameraView", view.name)
                            val canMeasure = !viewAware || view == CameraView.SIDE || view == CameraView.FRONT
                            add("start", rep.start?.takeIf { canMeasure }?.anglesJson(type) ?: JsonNull.INSTANCE)
                            add("lowest", rep.deepest?.takeIf { canMeasure }?.anglesJson(type) ?: JsonNull.INSTANCE)
                            add("end", rep.end?.takeIf { canMeasure }?.anglesJson(type) ?: JsonNull.INSTANCE)
                        })
                    }
                })
            })
        }
        return bounded(session(type, "REPETITIONS", sets, viewAware))
    }

    fun hold(measurements: List<HoldSetPoseMeasurement>, viewAware: Boolean = false): String? {
        val rows = if (viewAware) measurements else measurements.filter {
            it.cameraView == null || it.cameraView == CameraView.SIDE
        }
        if (rows.isEmpty() || viewAware && rows.none { it.cameraView != null }) return null
        val sets = JsonArray()
        rows.forEach { set ->
            sets.add(JsonObject().apply {
                addProperty("setNumber", set.setNumber)
                addProperty("acceptedHoldMs", set.acceptedHoldMs)
                addProperty("measuredFrames", set.measuredFrames)
                if (viewAware) addProperty("cameraView", (set.cameraView ?: CameraView.UNCONFIRMED).name)
                add("angleRangesDeg", JsonObject().apply {
                    set.ranges.filter { !viewAware || set.cameraView == CameraView.SIDE }.forEach { (angle, range) ->
                        add(angle.name, JsonObject().apply {
                            addProperty("min", range.minDegrees)
                            addProperty("max", range.maxDegrees)
                        })
                    }
                })
            })
        }
        return bounded(session(ExerciseType.PLANK, "HOLD", sets, viewAware))
    }

    private fun bounded(json: String): String? = json.takeIf { it.toByteArray(Charsets.UTF_8).size <= 262_144 }

    private fun session(type: ExerciseType, measurementType: String, sets: JsonArray, viewAware: Boolean): String =
        JsonObject().apply {
            addProperty("schemaVersion", if (viewAware) 2 else 1)
            addProperty("exerciseType", type.name)
            addProperty("measurementType", measurementType)
            add("sets", sets)
        }.toString()

    private fun PoseAngleSample.anglesJson(type: ExerciseType) = JsonObject().apply {
        angles.forEach { (angle, degrees) ->
            // The live lunge analyzer uses the sign for direction; the record schema measures tilt magnitude.
            val value = if (type == ExerciseType.LUNGE && angle == PoseAngle.TRUNK_INCLINATION)
                kotlin.math.abs(degrees) else degrees
            addProperty(angle.name, value)
        }
    }

    private fun RepetitionPoseMeasurement.cameraView(): CameraView? {
        val views = listOfNotNull(start?.cameraView, deepest?.cameraView, end?.cameraView).distinct()
        return if (views.size > 1) CameraView.UNCONFIRMED else views.singleOrNull()
    }
}
