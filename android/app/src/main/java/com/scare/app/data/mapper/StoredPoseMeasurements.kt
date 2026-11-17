package com.scare.app.data.mapper

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.scare.app.analysis.common.MeasuredSide
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.session.HoldSetPoseMeasurement
import com.scare.app.session.PoseAngleRange
import com.scare.app.session.RepetitionPoseMeasurement

/** Restores the selected angles retained by schema 1, without reconstructing raw pose frames. */
internal data class StoredPoseMeasurements(val repetitions: List<RepetitionPoseMeasurement>,
    val holds: List<HoldSetPoseMeasurement>) {
    companion object {
        fun read(root: JsonObject, exercise: String): StoredPoseMeasurements {
            require(root.toString().toByteArray(Charsets.UTF_8).size <= 262144)
            require(root.get("schemaVersion").integer() == 1 && root.get("exerciseType").asString == exercise)
            val hold = exercise == "PLANK"
            require(root.get("measurementType").asString == if (hold) "HOLD" else "REPETITIONS")
            val allowed = when (exercise) {
                "SQUAT" -> setOf(PoseAngle.KNEE, PoseAngle.HIP, PoseAngle.TRUNK_INCLINATION, PoseAngle.SHANK_INCLINATION)
                "LUNGE" -> setOf(PoseAngle.LEFT_KNEE, PoseAngle.RIGHT_KNEE, PoseAngle.HIP, PoseAngle.TRUNK_INCLINATION)
                "PUSH_UP" -> setOf(PoseAngle.ELBOW, PoseAngle.BODY_ALIGNMENT)
                "PLANK" -> setOf(PoseAngle.ELBOW, PoseAngle.BODY_ALIGNMENT, PoseAngle.KNEE)
                else -> error("Unknown exercise")
            }
            val reps = mutableListOf<RepetitionPoseMeasurement>()
            val holds = mutableListOf<HoldSetPoseMeasurement>()
            val sets = root.getAsJsonArray("sets")
            require(sets.size() <= 100)
            var previousSet = 0
            sets.forEach { value ->
                val set = value.asJsonObject
                val number = set.get("setNumber").integer()
                require(number in (previousSet + 1)..100)
                previousSet = number
                if (hold) {
                    val ms = set.get("acceptedHoldMs").longInteger()
                    val frames = set.get("measuredFrames").longInteger()
                    require(ms >= 0 && frames in 0..Int.MAX_VALUE.toLong())
                    val ranges = set.getAsJsonObject("angleRangesDeg").entrySet().associate { (key, rangeValue) ->
                        val angle = PoseAngle.valueOf(key)
                        require(angle in allowed)
                        val range = rangeValue.asJsonObject
                        val min = range.get("min").angle()
                        val max = range.get("max").angle()
                        require(min <= max)
                        angle to PoseAngleRange(min, max)
                    }
                    holds += HoldSetPoseMeasurement(number, ms, frames, ranges)
                } else {
                    var previousRep = 0
                    set.getAsJsonArray("repetitions").forEach { row ->
                        val rep = row.asJsonObject
                        val repNumber = rep.get("repetitionNumber").integer()
                        require(repNumber in (previousRep + 1)..100000)
                        previousRep = repNumber
                        val side = rep.get("side")?.takeUnless { it.isJsonNull }?.let { MeasuredSide.valueOf(it.asString) }
                        val incomplete = rep.get("incomplete")
                        require(incomplete.isJsonPrimitive && incomplete.asJsonPrimitive.isBoolean)
                        fun sample(key: String): PoseAngleSample? = rep.get(key)?.takeUnless { it.isJsonNull }?.let {
                            val angles = it.asJsonObject.entrySet().filterNot { entry -> entry.value.isJsonNull }.associate { (name, degree) ->
                                val angle = PoseAngle.valueOf(name)
                                require(angle in allowed)
                                angle to degree.angle()
                            }
                            // Timestamps were intentionally omitted from the angle summary format.
                            PoseAngleSample(0, angles, side)
                        }
                        reps += RepetitionPoseMeasurement(number, repNumber, side,
                            sample("start"), sample("lowest"), sample("end"), incomplete.asBoolean)
                        require(reps.size <= 2000)
                    }
                }
            }
            return StoredPoseMeasurements(reps.toList(), holds.toList())
        }

        private fun JsonElement.longInteger(): Long {
            require(isJsonPrimitive && asJsonPrimitive.isNumber)
            return asBigDecimal.longValueExact()
        }
        private fun JsonElement.integer() = Math.toIntExact(longInteger())
        private fun JsonElement.angle(): Double {
            require(isJsonPrimitive && asJsonPrimitive.isNumber)
            return asDouble.also { require(it.isFinite() && it in 0.0..180.0) }
        }
    }
}
