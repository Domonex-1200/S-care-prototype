package com.scare.app.analysis.common

import kotlin.math.abs
import kotlin.math.roundToInt

/** Seven angle checkpoints ordered from the start through descent, bottom and return. */
internal class RepetitionPhaseComparison(
    private val top: Double,
    private val bottom: Double,
    private val correction: PostureFeedback,
    private val meetsReference: (PoseAngleSample, Int) -> Boolean?
) {
    private data class Observation(val distance: Double, val meets: Boolean)
    private val checkpoints = arrayOfNulls<Observation>(7)
    private var hasBottom = false
    private var initial: PoseAngleSample? = null
    private var side: MeasuredSide? = null

    fun clear() {
        checkpoints.fill(null)
        hasBottom = false
        initial = null
        side = null
    }

    fun observe(sample: PoseAngleSample?, isTop: Boolean, isBottom: Boolean): PostureFeedback? {
        if (sample == null) {
            clear()
            return null
        }
        if (isTop) {
            val beforeClear = if (hasBottom && sample.side == side) {
                record(6, sample, 0.0)
                correction.takeIf { checkpoints.count { it?.meets == false } >= 2 }
            } else null
            clear()
            initial = sample
            return beforeClear
        }
        val start = initial ?: return null
        val driver = sample.depthAngle?.let(sample.angles::get) ?: return null
        if (side == null) {
            side = sample.side
            record(0, start, 0.0)
        }
        if (side != sample.side) {
            clear()
            return null
        }
        val idealPoint = 3 * ((top - driver) / (top - bottom)).coerceIn(0.0, 1.0)
        val bendLevel = idealPoint.roundToInt().coerceIn(1, 3)
        if (bendLevel == 3 && isBottom) {
            hasBottom = true
            record(3, sample, abs(idealPoint - 3))
        } else if (bendLevel < 3 && abs(idealPoint - bendLevel) <= 0.5) {
            record(if (hasBottom) 6 - bendLevel else bendLevel, sample, abs(idealPoint - bendLevel))
        }
        return correction.takeIf { checkpoints.count { it?.meets == false } >= 2 }
    }

    private fun record(index: Int, sample: PoseAngleSample, distance: Double) {
        val matched = meetsReference(sample, index) ?: return
        if ((checkpoints[index]?.distance ?: Double.POSITIVE_INFINITY) > distance)
            checkpoints[index] = Observation(distance, matched)
    }
}
