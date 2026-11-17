package com.scare.app.ui.exercise

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.sqrt

/** Deterministic geometry from the existing runtime fixture; no production debug shortcut. */
internal object ResultPoseFixture {
    fun knees(time: Long, leftAngle: Double = 170.0, rightAngle: Double = leftAngle,
              leftAnkleX: Float = 0.5f, rightAnkleX: Float = 0.5f): PoseFrame {
        fun leg(left: Boolean, angle: Double, x: Float): List<PosePoint> {
            val radians = Math.toRadians(angle)
            val hipX = x + (sin(radians) * 0.15).toFloat()
            val hipY = 0.60f + (cos(radians) * 0.15).toFloat()
            val names = if (left) listOf(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP,
                PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE) else listOf(
                PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)
            return listOf(point(names[0], hipX.toDouble(), (hipY - 0.15f).toDouble()),
                point(names[1], hipX.toDouble(), hipY.toDouble()),
                point(names[2], x.toDouble(), 0.60), point(names[3], x.toDouble(), 0.82))
        }
        return frame(time, leg(true, leftAngle, leftAnkleX) + leg(false, rightAngle, rightAnkleX))
    }

    fun pushUp(time: Long, elbow: Double = 170.0, bodyAngle: Double = 175.0): PoseFrame {
        fun side(left: Boolean): List<PosePoint> {
            val hipX = if (left) 0.50 else 0.55
            val sx = hipX - 0.10
            val sy = 0.40
            val dx = sx - hipX
            val dy = sy - 0.50
            val magnitude = sqrt(dx * dx + dy * dy)
            val body = Math.toRadians(bodyAngle)
            val ankleX = hipX + 0.20 * (cos(body) * dx - sin(body) * dy) / magnitude
            val ankleY = 0.50 + 0.20 * (sin(body) * dx + cos(body) * dy) / magnitude
            val ex = sx + 0.10
            val radians = Math.toRadians(elbow)
            val wx = ex + 0.10 * cos(Math.PI - radians)
            val wy = sy - 0.10 * sin(Math.PI - radians)
            val names = if (left) listOf(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW,
                PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_ANKLE) else listOf(
                PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST,
                PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_ANKLE)
            return listOf(point(names[0], sx, sy), point(names[1], ex, sy), point(names[2], wx, wy),
                point(names[3], hipX, 0.50), point(names[4], ankleX, ankleY))
        }
        return frame(time, side(true) + side(false))
    }

    private fun frame(time: Long, points: List<PosePoint>) =
        PoseFrame(time, points.associateBy { it.landmark }, 1000, 1000)

    private fun point(name: PoseLandmark, x: Double, y: Double) =
        PosePoint(name, x.toFloat(), y.toFloat(), 0f, 0.9f, 0.9f)
}

