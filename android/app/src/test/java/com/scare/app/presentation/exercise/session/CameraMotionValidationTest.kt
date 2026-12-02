package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.RepetitionRejection
import com.scare.app.analysis.lunge.LungeThresholds
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.plank.PlankFeedbackCode
import com.scare.app.analysis.plank.PlankPhase
import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.analysis.pushup.PushUpThresholds
import com.scare.app.analysis.squat.SquatThresholds
import com.scare.app.fixture.PoseFrameFixture
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PoseLandmark.*
import com.scare.app.presentation.exercise.plank.PlankHoldRuntime
import com.scare.app.presentation.exercise.plank.PlankSessionConfig
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.PlankWorkoutGoal
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraMotionValidationTest {
    @Test fun `moving only the ankle is not a squat even if the knee angle reaches depth`() {
        val runtime = repetitions(ExerciseType.SQUAT)
        val top = squatTop(10)
        val falseBottom = top.copy(timestampMs = 310, points = top.points + (
            LEFT_ANKLE to top.points.getValue(LEFT_ANKLE).copy(x = 0.72f, y = 0.65f)))
        runtime.feed(top, falseBottom, squatTop(610))
        assertEquals(0, runtime.snapshot().totalRepetitions)
    }

    @Test fun `quick squat counts on return with measured depth and hip travel`() {
        val runtime = repetitions(ExerciseType.SQUAT)
        // The camera sees about 102 degrees, within the trial depth tolerance.
        runtime.feed(squatTop(10), squatBottom(150))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        runtime.feed(squatTop(290))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `squat needs a measured bottom and rejects a long tracking gap`() {
        val shallow = repetitions(ExerciseType.SQUAT)
        shallow.feed(squatTop(10), squatBottom(150, hipY = 0.49), squatTop(290))
        assertEquals(0, shallow.snapshot().totalRepetitions)

        val interrupted = repetitions(ExerciseType.SQUAT)
        interrupted.feed(squatTop(10), squatBottom(600), squatTop(750))
        assertEquals(0, interrupted.snapshot().totalRepetitions)
    }

    @Test fun `squat does not count a bent knee when the hips barely drop`() {
        val runtime = repetitions(ExerciseType.SQUAT)
        val bottom = pose(160, mapOf(
            LEFT_SHOULDER to (0.50 to 0.26), LEFT_HIP to (0.50 to 0.46),
            LEFT_KNEE to (0.73 to 0.65), LEFT_ANKLE to (0.50 to 0.86)
        ))
        runtime.feed(squatTop(10), bottom, squatTop(310))
        assertEquals(0, runtime.snapshot().totalRepetitions)
    }

    @Test fun `pushup does not count wrist motion with a stationary body`() {
        val runtime = repetitions(ExerciseType.PUSH_UP)
        runtime.feed(RepetitionPoseFixture.pushUp(10, 170.0), RepetitionPoseFixture.pushUp(310, 95.0),
            RepetitionPoseFixture.pushUp(610, 170.0))
        assertEquals(0, runtime.snapshot().totalRepetitions)
    }

    @Test fun `pushup does not count when the chest drops but the hips stay put`() {
        val runtime = repetitions(ExerciseType.PUSH_UP)
        fun frame(time: Long, down: Boolean) = pose(time, mapOf(
            LEFT_SHOULDER to if (down) (0.25 to 0.46) else (0.24 to 0.40),
            LEFT_ELBOW to if (down) (0.165 to 0.54) else (0.24 to 0.54),
            LEFT_WRIST to (0.24 to 0.68), LEFT_HIP to (0.52 to 0.50),
            LEFT_ANKLE to (0.80 to 0.60)
        ))
        runtime.feed(frame(10, false), frame(160, true), frame(310, false))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        assertEquals(mapOf(RepetitionRejection.BODY_TRAVEL to 1L), runtime.diagnosticSnapshot().rejections)
    }

    @Test fun `pushup rejects brief landmark spikes but counts a quick complete motion`() {
        val spike = repetitions(ExerciseType.PUSH_UP)
        spike.feed(pushUp(10), pushUp(30, lowered = true), pushUp(50))
        assertEquals(0, spike.snapshot().totalRepetitions)

        val runtime = repetitions(ExerciseType.PUSH_UP)
        runtime.feed(pushUp(10), pushUp(130, lowered = true), pushUp(250))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `side pushup can start with the projected elbow from the device report`() {
        val runtime = repetitions(ExerciseType.PUSH_UP)
        fun frame(time: Long, down: Boolean) = pose(time, mapOf(
            LEFT_SHOULDER to if (down) (.386 to .383) else (.335 to .286),
            LEFT_ELBOW to if (down) (.302 to .388) else (.348 to .381),
            LEFT_WRIST to (.324 to .477), LEFT_HIP to if (down) (.526 to .385) else (.509 to .328),
            LEFT_ANKLE to (.781 to .452)
        ))
        runtime.feed(frame(10, false))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        runtime.feed(frame(310, true), frame(610, false))
        assertEquals(1, runtime.snapshot().totalRepetitions)
        assertEquals(listOf(1), runtime.diagnosticSnapshot().events.mapNotNull { it.acceptedRepetitions })
    }

    @Test fun `camera capture and inference timing are measured separately on replay`() {
        val clock = FakeSessionClock()
        val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(ExerciseType.PUSH_UP, 2, 1), clock,
            RepetitionAnalyzerBinding.pushUp(testQuality, PushUpThresholds.CAMERA_PILOT), preparationDelayMs = 0)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun replay(frame: PoseFrame, responseDelayMs: Long) {
            val token = runtime.captureInput(frame.timestampMs)
            clock.advance(responseDelayMs)
            runtime.onFrame(frame, token)
        }
        replay(pushUp(10), 35)
        runtime.captureInput(150) // Camera input with a missing callback.
        replay(pushUp(610, lowered = true), 72)
        replay(pushUp(740), 40)
        val report = runtime.diagnosticSnapshot()
        assertEquals(4L, report.captures)
        assertEquals(3L, report.callbacks)
        assertEquals(72L, report.callbackLag.maxMs)
        assertEquals(600L, report.frameGap.maxMs)
        assertEquals(1L, report.frameGap.over450Ms)
        assertEquals(mapOf(RepetitionRejection.OBSERVATION_GAP to 1L), report.rejections)
    }

    @Test fun `brief low confidence leaves observed pushup endpoints available for scoring`() {
        val runtime = repetitions(ExerciseType.PUSH_UP)
        val weak = pushUp(190).let { frame ->
            frame.copy(points = frame.points.mapValues { (_, point) -> point.copy(visibility = 0.1f) })
        }
        runtime.feed(pushUp(10), pushUp(130, lowered = true), weak, pushUp(260))
        val state = runtime.snapshot()
        assertEquals(1, state.totalRepetitions)
        val measured = checkNotNull(state.outcome).poseMeasurements.single()
        assertFalse(measured.incomplete)
        assertEquals(10L, measured.start?.timestampMs)
        assertEquals(130L, measured.deepest?.timestampMs)
        assertEquals(260L, measured.end?.timestampMs)
    }

    @Test fun `lunge starts and finishes with a slightly bent back knee in split stance`() {
        val runtime = repetitions(ExerciseType.LUNGE)
        fun knees(time: Long, front: Double, rear: Double) =
            RepetitionPoseFixture.knees(time, front, rear, 0.75f, 0.40f)
        runtime.feed(knees(10, 170.0, 150.0))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        runtime.feed(knees(310, 90.0, 130.0), knees(610, 170.0, 150.0))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `lunge does not count knee flexion with almost stationary hips`() {
        val runtime = repetitions(ExerciseType.LUNGE)
        fun frame(time: Long, down: Boolean) = pose(time, mapOf(
            LEFT_SHOULDER to (0.50 to 0.23), LEFT_HIP to (0.50 to if (down) 0.45 else 0.43),
            LEFT_KNEE to if (down) (0.82 to 0.55) else (0.62 to 0.65),
            LEFT_ANKLE to (0.72 to 0.86),
            RIGHT_SHOULDER to (0.48 to 0.23), RIGHT_HIP to (0.48 to if (down) 0.45 else 0.43),
            RIGHT_KNEE to (0.39 to 0.65), RIGHT_ANKLE to (0.29 to 0.86)
        ))
        runtime.feed(frame(10, false), frame(160, true), frame(310, false))
        assertEquals(0, runtime.snapshot().totalRepetitions)
    }

    @Test fun `lunge counts a quick step and return when the other foot stays planted`() {
        val runtime = repetitions(ExerciseType.LUNGE)
        runtime.feed(
            RepetitionPoseFixture.knees(10, 170.0, 170.0, 0.42f, 0.40f),
            RepetitionPoseFixture.knees(130, 90.0, 130.0, 0.75f, 0.40f)
        )
        assertEquals(0, runtime.snapshot().totalRepetitions)
        runtime.feed(RepetitionPoseFixture.knees(250, 170.0, 170.0, 0.42f, 0.40f))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `side lunge can start and count when the back knee is occluded`() {
        val runtime = repetitions(ExerciseType.LUNGE)
        fun frame(time: Long, down: Boolean): PoseFrame {
            val frame = pose(time, mapOf(
                LEFT_SHOULDER to if (down) (.49 to .22) else (.54 to .09),
                LEFT_HIP to if (down) (.53 to .36) else (.55 to .22),
                LEFT_KNEE to if (down) (.418 to .40) else (.508 to .36),
                LEFT_ANKLE to (.459 to .50), RIGHT_ANKLE to (.657 to .50)
            ))
            return frame.copy(points = frame.points + (RIGHT_ANKLE to frame.points.getValue(RIGHT_ANKLE).copy(visibility = .35f)))
        }
        runtime.feed(frame(10, false))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        runtime.feed(frame(310, true), frame(610, false))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `lunge rejects a deep pose between two displaced support feet`() {
        val runtime = repetitions(ExerciseType.LUNGE)
        runtime.feed(
            RepetitionPoseFixture.knees(10, 170.0, 150.0, 0.65f, 0.30f),
            RepetitionPoseFixture.knees(160, 90.0, 130.0, 0.75f, 0.40f),
            RepetitionPoseFixture.knees(310, 170.0, 150.0, 0.65f, 0.30f)
        )
        assertEquals(0, runtime.snapshot().totalRepetitions)
    }

    @Test fun `bent back knee alone is not lunge ready without a split stance`() {
        val runtime = repetitions(ExerciseType.LUNGE)
        runtime.feed(RepetitionPoseFixture.knees(10, 170.0, 140.0, 0.51f, 0.50f))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
    }

    @Test fun `plank rejects standing and credits only closely observed horizontal hold`() {
        val config = PlankSessionConfig(PlankWorkoutGoal(5_000, 1), PlankThresholds.CAMERA_PILOT,
            PlankSessionConfig.CAMERA_MAX_OBSERVATION_GAP_MS)
        val runtime = PlankHoldRuntime(FakeSessionClock(), PlankAnalyzer(testQuality, config.thresholds),
            config, preparationDelayMs = 0)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feed(time: Long, joints: Map<PoseLandmark, Pair<Double, Double>>) =
            runtime.onFrame(pose(time, joints), runtime.captureInput(time))

        val upright = mapOf(LEFT_SHOULDER to (0.4 to 0.25), LEFT_ELBOW to (0.4 to 0.38),
            LEFT_WRIST to (0.54 to 0.38), LEFT_HIP to (0.4 to 0.48), LEFT_KNEE to (0.4 to 0.63),
            LEFT_ANKLE to (0.4 to 0.80))
        assertEquals(PlankPhase.READY, feed(100, upright)?.phase)
        assertTrue(feed(2_000, upright)?.feedback?.any { it.code == PlankFeedbackCode.POSITION_NOT_HORIZONTAL } == true)
        assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)

        val horizontal = mapOf(LEFT_SHOULDER to (0.20 to 0.40), LEFT_ELBOW to (0.20 to 0.52),
            LEFT_WRIST to (0.30 to 0.52), LEFT_HIP to (0.43 to 0.40), LEFT_KNEE to (0.63 to 0.40),
            LEFT_ANKLE to (0.83 to 0.40))
        assertEquals(PlankPhase.HOLDING, feed(2_100, horizontal)?.phase)
        feed(4_000, horizontal)
        assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)
        feed(4_100, horizontal)
        assertEquals(100L, runtime.snapshot().acceptedHoldDurationMs)
    }

    private fun repetitions(type: ExerciseType): WorkoutSessionRuntime {
        val binding = when (type) {
            ExerciseType.SQUAT -> RepetitionAnalyzerBinding.squat(testQuality, SquatThresholds.CAMERA_PILOT)
            ExerciseType.PUSH_UP -> RepetitionAnalyzerBinding.pushUp(testQuality, PushUpThresholds.CAMERA_PILOT)
            ExerciseType.LUNGE -> RepetitionAnalyzerBinding.lunge(testQuality, LungeThresholds.CAMERA_PILOT)
            ExerciseType.PLANK -> error("Use the plank runtime")
        }
        return WorkoutSessionRuntime(RepetitionWorkoutGoal(type, 1, 1), FakeSessionClock(), binding,
            preparationDelayMs = 0).also { it.onUserEvent(WorkoutUserEvent.START) }
    }

    private fun WorkoutSessionRuntime.feed(vararg frames: PoseFrame) {
        for (frame in frames) onFrame(frame, captureInput(frame.timestampMs))
    }

    private fun squatTop(time: Long) = pose(time, mapOf(
        LEFT_SHOULDER to (0.50 to 0.24), LEFT_HIP to (0.50 to 0.44),
        LEFT_KNEE to (0.50 to 0.65), LEFT_ANKLE to (0.50 to 0.86)
    ))

    private fun squatBottom(time: Long, hipY: Double = 0.56) = pose(time, mapOf(
        LEFT_SHOULDER to (0.40 to 0.35), LEFT_HIP to (0.36 to hipY),
        LEFT_KNEE to (0.55 to 0.65), LEFT_ANKLE to (0.50 to 0.86)
    ))

    private fun pushUp(time: Long, lowered: Boolean = false) = pose(time, mapOf(
        LEFT_SHOULDER to if (lowered) (0.30 to 0.48) else (0.25 to 0.36),
        LEFT_ELBOW to if (lowered) (0.225 to 0.50) else (0.25 to 0.47),
        LEFT_WRIST to (0.25 to 0.58),
        LEFT_HIP to if (lowered) (0.49 to 0.47) else (0.46 to 0.40),
        LEFT_ANKLE to (0.78 to 0.46)
    ))

    private fun pose(time: Long, joints: Map<PoseLandmark, Pair<Double, Double>>): PoseFrame =
        PoseFrameFixture.frame(time, joints.mapValues { (joint, xy) ->
            PoseFrameFixture.point(joint, xy.first.toFloat(), xy.second.toFloat(), 0f, 0.9f, 0.9f)
        }, 1000, 1000)
}
