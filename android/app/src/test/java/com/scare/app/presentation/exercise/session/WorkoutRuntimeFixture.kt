package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.fixture.PoseFrameFixture
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.RepetitionWorkoutGoal
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal val testQuality = PoseQualityThresholds(0.5f, 0.5f)

internal object RepetitionPoseFixture {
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
        PoseFrameFixture.frame(time, points.associateBy { it.landmark }, 1000, 1000)

    private fun point(name: PoseLandmark, x: Double, y: Double) =
        PoseFrameFixture.point(name, x.toFloat(), y.toFloat(), 0f, 0.9f, 0.9f)
}

internal class WorkoutRuntimeFixture(repetitions: Int = 2, sets: Int = 2,
    val type: ExerciseType = ExerciseType.SQUAT, preparationDelayMs: Long? = null) {
    val clock = FakeSessionClock()
    val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(type, repetitions, sets), clock,
        when (type) {
            ExerciseType.SQUAT -> RepetitionAnalyzerBinding.squat(testQuality)
            ExerciseType.LUNGE -> RepetitionAnalyzerBinding.lunge(testQuality)
            ExerciseType.PUSH_UP -> RepetitionAnalyzerBinding.pushUp(testQuality)
            ExerciseType.PLANK -> error("Unsupported")
        }, preparationDelayMs)
    var timestamp = 0L
    val state get() = runtime.snapshot()

    fun frame(angle: Double = 170.0): PoseFrame {
        timestamp += 10
        return when (type) {
            ExerciseType.PUSH_UP -> RepetitionPoseFixture.pushUp(timestamp, angle)
            ExerciseType.LUNGE -> RepetitionPoseFixture.knees(timestamp, angle, 170.0, 0.75f, 0.4f)
            else -> RepetitionPoseFixture.knees(timestamp, angle)
        }
    }

    fun feed(angle: Double = 170.0): WorkoutProcessedFrame? {
        val frame = frame(angle)
        return runtime.onFrame(frame, runtime.captureInput(frame.timestampMs))
    }

    fun start() {
        runtime.onUserEvent(WorkoutUserEvent.START)
        feed()
    }

    fun repetition() {
        feed(120.0)
        feed(90.0)
        feed(120.0)
        feed(170.0)
    }
}
