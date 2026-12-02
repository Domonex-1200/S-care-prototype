package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.CameraViewMonitor
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.RepetitionRejection
import com.scare.app.analysis.lunge.LungeThresholds
import com.scare.app.analysis.pushup.PushUpThresholds
import com.scare.app.analysis.squat.SquatThresholds
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.fixture.PoseFrameFixture
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PoseLandmark.*
import com.scare.app.presentation.exercise.plank.PlankHoldRuntime
import com.scare.app.presentation.exercise.plank.PlankSessionConfig
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.CameraReadiness
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.PlankWorkoutGoal
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.*
import org.junit.Test

class CameraViewAssessmentTest {
    @Test fun `automatic front squat waits for front after turning and preserves the first rep`() {
        val runtime = runtime(2)
        runtime.feed(front(10), front(80), front(150), front(270, lowered = true), front(410))
        assertEquals(1, runtime.snapshot().totalRepetitions)
        runtime.feed(front(510, lowered = true), side(620), side(760), side(910), side(1080))
        assertEquals(1, runtime.snapshot().totalRepetitions)
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(CameraView.FRONT to CameraView.SIDE, runtime.diagnosticSnapshot().events.last().direction)
        runtime.feed(side(1160), side(1295, lowered = true), side(1430))
        assertEquals(1, runtime.snapshot().totalRepetitions)
        runtime.feed(front(1580), front(1710, lowered = true), front(1840))
        val state = runtime.snapshot()
        assertEquals(2, state.totalRepetitions)
        val outcome = checkNotNull(state.outcome)
        val (frontal, secondFrontal) = outcome.poseMeasurements
        assertFalse(frontal.incomplete)
        assertFalse(secondFrontal.incomplete)
        assertEquals(CameraView.FRONT, frontal.deepest?.cameraView)
        assertTrue(checkNotNull(frontal.deepest).angles.containsKey(PoseAngle.FRONT_KNEE_INWARD))
        assertFalse(checkNotNull(frontal.deepest).angles.containsKey(PoseAngle.KNEE))
        assertEquals(CameraView.FRONT, secondFrontal.deepest?.cameraView)
        val snapshot = RecordSaveSnapshot.from(outcome)
        assertNull(snapshot.request.poseMeasurements)
        val views = snapshot.request.poseViewMeasurements!!.getAsJsonArray("sets")[0].asJsonObject
            .getAsJsonArray("repetitions").map { it.asJsonObject }
        assertEquals(listOf("FRONT", "FRONT"), views.map { it.get("cameraView").asString })
        assertFalse(views[0].getAsJsonObject("lowest").has("FRONT_BEND"))
    }

    @Test fun `oblique pose cannot start an automatic squat session`() {
        val runtime = runtime(1)
        runtime.feed(side(10, width = .09), side(80, width = .09), side(150, width = .09),
            side(290, lowered = true, width = .09), side(430, width = .09))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(CameraView.UNCONFIRMED, runtime.snapshot().readiness?.cameraView)
    }

    @Test fun `a shallow frontal movement and returning without stable feet leave the count unchanged`() {
        val runtime = runtime(1)
        runtime.feed(front(10), front(80), front(150), front(280, lowered = true, drop = .03), front(420),
            front(550, lowered = true, footShift = .10), front(700))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
    }

    @Test fun `front squat keeps tracking when knees are occluded at depth without scoring that repetition`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = runtime(2, clock)
        fun feedAt(frame: PoseFrame) {
            clock.monotonicMs = frame.timestampMs
            runtime.feed(frame)
        }
        listOf(10L, 80L, 150L).forEach { feedAt(front(it)) }
        feedAt(front(280, lowered = true, drop = .09))
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 410L..1840L step 130L) {
            val pose = front(ms, lowered = true)
            val points = pose.points.toMutableMap()
            points[LEFT_KNEE] = points.getValue(LEFT_KNEE).copy(visibility = 0.1f)
            if (ms > 410L) points.remove(RIGHT_KNEE)
            feedAt(pose.copy(points = points))
            val state = runtime.snapshot()
            assertEquals(WorkoutSessionProgress.MEASURING, state.progress)
            assertEquals(CameraReadiness.READY, state.readiness?.level)
            assertEquals(segment, state.measurementSegmentId)
            assertEquals(0, state.totalRepetitions)
        }
        feedAt(front(1970, lowered = true, drop = .10))
        feedAt(front(2100))
        assertEquals(1, runtime.snapshot().totalRepetitions)
        feedAt(front(2230, lowered = true))
        feedAt(front(2360))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(2, outcome.totalRepetitions)
        val (occluded, clear) = outcome.poseMeasurements
        assertEquals(CameraView.FRONT, occluded.deepest?.cameraView)
        assertTrue(checkNotNull(occluded.deepest).angles.isEmpty())
        assertTrue(occluded.incomplete)
        assertTrue(checkNotNull(clear.deepest).angles.containsKey(PoseAngle.FRONT_KNEE_DIFFERENCE))
        assertFalse(clear.incomplete)
        val exported = RecordSaveSnapshot.from(outcome).request.poseViewMeasurements!!
            .getAsJsonArray("sets").single().asJsonObject.getAsJsonArray("repetitions")
        assertTrue(exported[0].asJsonObject.get("incomplete").asBoolean)
        assertEquals("FRONT", exported[0].asJsonObject.get("cameraView").asString)
        assertFalse(exported[0].asJsonObject.getAsJsonObject("lowest").has("FRONT_KNEE_INWARD"))
    }

    @Test fun `front squat cannot count a descent without both support ankles`() {
        val runtime = runtime(2)
        runtime.feed(front(10), front(80), front(150))
        val lowered = front(400, lowered = true)
        val occluded = lowered.copy(points = lowered.points - LEFT_ANKLE)
        val result = checkNotNull(runtime.onFrame(occluded, runtime.captureInput(occluded.timestampMs)))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, result.analysis.trackingStatus)
        assertEquals(CameraReadiness.ADJUST, runtime.snapshot().readiness?.level)
        assertEquals(listOf(LEFT_ANKLE), runtime.diagnosticSnapshot().unclearJoints)
        runtime.feed(front(550))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        runtime.feed(front(700, lowered = true), front(850))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `front squat uses observed heel and toe motion when ankles become unreliable at depth`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = runtime(1, clock)
        fun feedAt(pose: PoseFrame) {
            clock.monotonicMs = pose.timestampMs
            runtime.feed(pose)
        }
        listOf(10L, 80L, 150L).forEach { feedAt(withFootMarkers(front(it))) }
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 280L..1710L step 130L) {
            val lowered = withFootMarkers(front(ms, lowered = true))
            val points = lowered.points - LEFT_ANKLE - RIGHT_ANKLE - RIGHT_HEEL
            feedAt(lowered.copy(points = points))
            assertEquals(CameraReadiness.READY, runtime.snapshot().readiness?.level)
            assertEquals(segment, runtime.snapshot().measurementSegmentId)
        }
        feedAt(withFootMarkers(front(1840)))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        assertTrue(outcome.poseMeasurements.single().incomplete)
        assertTrue(checkNotNull(outcome.poseMeasurements.single().deepest).angles.isEmpty())
    }

    @Test fun `front squat waits for missing foot evidence without requiring a new starting countdown`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = runtime(1, clock)
        fun feedAt(pose: PoseFrame) {
            clock.monotonicMs = pose.timestampMs
            runtime.feed(pose)
        }
        listOf(10L, 80L, 150L).forEach { feedAt(front(it)) }
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 280L..1710L step 130L) {
            val lowered = front(ms, lowered = true)
            feedAt(lowered.copy(points = lowered.points - LEFT_ANKLE - RIGHT_ANKLE))
        }
        val waiting = runtime.snapshot()
        assertEquals(WorkoutSessionProgress.MEASURING, waiting.progress)
        assertEquals(CameraReadiness.ADJUST, waiting.readiness?.level)
        assertEquals(segment, waiting.measurementSegmentId)
        assertEquals(0, waiting.totalRepetitions)
        assertTrue(runtime.diagnosticSnapshot().recoveries.isEmpty())
        assertEquals(MeasurementIssue.FOOT_SUPPORT_UNCLEAR, runtime.diagnosticSnapshot().issue)
        assertEquals(listOf(LEFT_ANKLE, RIGHT_ANKLE), runtime.diagnosticSnapshot().unclearJoints)
        feedAt(front(1840))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        feedAt(front(1970, lowered = true))
        feedAt(front(2100))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `a moved heel and toe cannot replace a planted ankle for front squat depth`() {
        val runtime = runtime(1)
        listOf(10L, 80L, 150L).forEach { runtime.feed(withFootMarkers(front(it))) }
        for (ms in listOf(280L, 410L)) {
            val lowered = withFootMarkers(front(ms, lowered = true, footShift = .10))
            runtime.feed(lowered.copy(points = lowered.points - LEFT_ANKLE))
        }
        runtime.feed(withFootMarkers(front(540)))
        assertEquals(0, runtime.snapshot().totalRepetitions)
    }

    @Test fun `front squat with fixed feet does not change direction when the torso appears narrower at depth`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = runtime(1, clock)
        fun feedAt(frame: PoseFrame) {
            clock.monotonicMs = frame.timestampMs
            runtime.feed(frame)
        }
        listOf(10L, 80L, 150L).forEach { feedAt(front(it)) }
        val segment = runtime.snapshot().measurementSegmentId
        feedAt(narrowFrontTorso(front(280, lowered = true, drop = .07)))
        for (ms in 410L..1060L step 130L) feedAt(narrowFrontTorso(front(ms, lowered = true)))
        assertEquals(segment, runtime.snapshot().measurementSegmentId)
        assertEquals(CameraView.FRONT, runtime.snapshot().readiness?.cameraView)
        assertEquals(CameraReadiness.READY, runtime.snapshot().readiness?.level)
        assertTrue(runtime.diagnosticSnapshot().recoveries.isEmpty())
        feedAt(front(1190))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        assertTrue(outcome.poseMeasurements.single().incomplete)
        assertTrue(checkNotNull(outcome.poseMeasurements.single().deepest).angles.isEmpty())
    }

    @Test fun `automatic front squat does not switch its analyzer during a centered crouch with support drift`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = runtime(1, clock)
        fun feedAt(pose: PoseFrame) {
            clock.monotonicMs = pose.timestampMs
            runtime.feed(pose)
        }
        listOf(10L, 80L, 150L).forEach { feedAt(front(it)) }
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 280L..1060L step 130L) {
            feedAt(narrowFrontTorso(front(ms, lowered = true, footShift = .08)))
        }
        val crouched = runtime.snapshot()
        assertEquals(CameraView.FRONT, crouched.readiness?.cameraView)
        assertEquals(WorkoutSessionProgress.MEASURING, crouched.progress)
        assertEquals(segment, crouched.measurementSegmentId)
        assertFalse(runtime.diagnosticSnapshot().recoveries.containsKey(RecoveryTrigger.DIRECTION_CHANGED))
        feedAt(front(1190))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        feedAt(front(1320, lowered = true))
        feedAt(front(1450))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `fixed front squat waits for front and continues despite ambiguous torso estimates during a supported descent`() {
        val runtime = runtime(1, selectedView = CameraView.FRONT)
        runtime.feed(narrowFrontTorso(front(10)), narrowFrontTorso(front(80)), narrowFrontTorso(front(150)))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        runtime.feed(front(180))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 280L..1060L step 130L) runtime.feed(narrowFrontTorso(front(ms, lowered = true)))
        assertEquals(segment, runtime.snapshot().measurementSegmentId)
        assertEquals(CameraView.FRONT, runtime.snapshot().readiness?.cameraView)
        assertEquals(CameraView.FRONT, runtime.diagnosticSnapshot().selectedView)
        assertTrue(runtime.diagnosticSnapshot().recoveries.isEmpty())
        runtime.feed(front(1190))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        val rep = outcome.poseMeasurements.single()
        assertEquals(CameraView.UNCONFIRMED, rep.deepest?.cameraView)
        assertTrue(rep.incomplete)
        assertTrue(checkNotNull(rep.deepest).angles.isEmpty())
    }

    @Test fun `side squat accepts slow movement with or without a pause at depth`() {
        fun pose(time: Long, depth: Double, ankleShift: Float = 0f): PoseFrame {
            val top = side(time)
            val bottom = side(time, lowered = true)
            val interpolated = top.copy(points = top.points.mapValues { (joint, point) ->
                val low = bottom.points.getValue(joint)
                point.copy(x = (point.x + (low.x - point.x) * depth).toFloat(),
                    y = (point.y + (low.y - point.y) * depth).toFloat())
            })
            val planted = withFootMarkers(interpolated)
            return planted.copy(points = planted.points.mapValues { (joint, point) ->
                if (joint == LEFT_ANKLE || joint == RIGHT_ANKLE) point.copy(y = point.y - ankleShift) else point
            })
        }

        for (hold in listOf(0L, 500L, 1_500L, 4_500L)) {
            val runtime = runtime(2, selectedView = CameraView.SIDE)
            runtime.feed(pose(100, 0.0))
            for (step in 0..10) runtime.feed(pose(220L + 100L * step, step / 10.0))
            for (time in 100L..hold step 100L) runtime.feed(pose(1220L + time, 1.0, .050f))
            assertEquals(0, runtime.snapshot().totalRepetitions)
            for (step in 1..10) runtime.feed(pose(1220L + hold + 100L * step, 1 - step / 10.0))
            assertEquals("holdMs=$hold", 1, runtime.snapshot().totalRepetitions)
            assertEquals(emptyMap<RepetitionRejection, Long>(), runtime.diagnosticSnapshot().rejections)
            assertEquals(0, runtime.diagnosticSnapshot().repetitionsWithHeelLift)
        }
    }

    @Test fun `a lifted or briefly hidden heel does not veto an otherwise measured side squat`() {
        for (visibleHeel in listOf(true, false)) {
            val runtime = runtime(2, selectedView = CameraView.SIDE)
            runtime.feed(withFootMarkers(side(100)))
            for (time in 220L..720L step 100L) {
                val bottom = withFootMarkers(side(time, lowered = true))
                runtime.feed(bottom.copy(points = if (visibleHeel) bottom.points.mapValues { (joint, point) ->
                    if (joint == LEFT_HEEL || joint == RIGHT_HEEL) point.copy(y = point.y - .06f) else point
                } else bottom.points - LEFT_HEEL - RIGHT_HEEL))
            }
            runtime.feed(withFootMarkers(side(840)))
            assertEquals(1, runtime.snapshot().totalRepetitions)
            assertEquals(if (visibleHeel) 1 else 0, runtime.diagnosticSnapshot().repetitionsWithHeelLift)
        }
    }

    @Test fun `fixed side squat counts through a conflicting frontal estimate and leaves its posture unscored`() {
        val runtime = runtime(1, selectedView = CameraView.SIDE)
        runtime.feed(side(10), side(80), side(150))
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 280L..930L step 130L) {
            val lateral = side(ms, lowered = true)
            val wide = side(ms, lowered = true, width = .22)
            runtime.feed(lateral.copy(points = lateral.points + listOf(RIGHT_SHOULDER, RIGHT_HIP)
                .associateWith(wide.points::getValue)))
        }
        assertEquals(segment, runtime.snapshot().measurementSegmentId)
        assertEquals(CameraView.SIDE, runtime.snapshot().readiness?.cameraView)
        assertEquals(CameraView.SIDE, runtime.diagnosticSnapshot().selectedView)
        assertTrue(runtime.diagnosticSnapshot().recoveries.isEmpty())
        runtime.feed(side(1060))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        val rep = RecordSaveSnapshot.from(outcome).request.poseViewMeasurements!!
            .getAsJsonArray("sets").single().asJsonObject.getAsJsonArray("repetitions").single().asJsonObject
        assertEquals("UNCONFIRMED", rep.get("cameraView").asString)
        assertTrue(rep.get("lowest").isJsonNull)
    }

    @Test fun `selected front squat keeps four reps and resumes after a sustained turn and return at a new position`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(ExerciseType.SQUAT, 5, 1), clock,
            RepetitionAnalyzerBinding.squat(testQuality, SquatThresholds.CAMERA_PILOT), 0, 3000,
            testQuality, CameraView.FRONT)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feedAt(frame: PoseFrame) {
            clock.monotonicMs = frame.timestampMs
            runtime.feed(frame)
        }
        feedAt(front(100))
        for (time in listOf(260L, 620L, 980L, 1340L)) {
            feedAt(front(time, lowered = true))
            feedAt(front(time + 200))
        }
        assertEquals(4, runtime.snapshot().totalRepetitions)
        for (time in 1670L..2450L step 130L) feedAt(side(time))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(4, runtime.snapshot().totalRepetitions)
        assertEquals(CameraView.FRONT, runtime.snapshot().readiness?.cameraView)
        assertTrue(checkNotNull(runtime.snapshot().readiness).awaitingCameraView)
        assertEquals(1L, runtime.diagnosticSnapshot().recoveries[RecoveryTrigger.DIRECTION_CHANGED])
        feedAt(movedFront(2540, lowered = true))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        for (time in 2580L..5580L step 150L) feedAt(movedFront(time))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        assertEquals(4, runtime.snapshot().totalRepetitions)
        feedAt(movedFront(5740, lowered = true))
        feedAt(movedFront(5940))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(5, outcome.totalRepetitions)
        assertEquals((1..5).toList(), outcome.poseMeasurements.map { it.repetitionNumber })
    }

    @Test fun `selected front squat recaptures standing position after a brief turn without counting the turn`() {
        val runtime = runtime(2, selectedView = CameraView.FRONT)
        runtime.feed(front(100), front(250, lowered = true), front(450))
        val segment = runtime.snapshot().measurementSegmentId
        runtime.feed(side(580), side(710), movedFront(840), movedFront(970))
        assertNotEquals(segment, runtime.snapshot().measurementSegmentId)
        assertEquals(1, runtime.snapshot().totalRepetitions)
        runtime.feed(movedFront(1100, lowered = true), movedFront(1240))
        assertEquals(2, checkNotNull(runtime.snapshot().outcome).totalRepetitions)
    }

    @Test fun `selected front squat keeps a supported descent whose torso briefly looks side on`() {
        val runtime = runtime(1, selectedView = CameraView.FRONT)
        runtime.feed(front(100), front(200))
        val segment = runtime.snapshot().measurementSegmentId
        for (time in 330L..980L step 130L) {
            runtime.feed(narrowFrontTorso(front(time, lowered = true), factor = .17f))
        }
        assertEquals(segment, runtime.snapshot().measurementSegmentId)
        assertFalse(checkNotNull(runtime.snapshot().readiness).awaitingCameraView)
        runtime.feed(front(1110))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        assertTrue(outcome.poseMeasurements.single().incomplete)
    }

    @Test fun `front squat uses the visible torso side and both fixed feet through a crouch`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = runtime(1, clock)
        fun feedAt(frame: PoseFrame) {
            clock.monotonicMs = frame.timestampMs
            runtime.feed(frame)
        }
        listOf(10L, 80L, 150L).forEach { feedAt(front(it)) }
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 280L..1840L step 130L) {
            val frame = front(ms, lowered = true)
            feedAt(frame.copy(points = frame.points - RIGHT_SHOULDER - RIGHT_HIP))
            val state = runtime.snapshot()
            assertEquals(segment, state.measurementSegmentId)
            assertEquals(CameraView.FRONT, state.readiness?.cameraView)
            assertEquals(CameraReadiness.READY, state.readiness?.level)
            assertEquals(0, state.totalRepetitions)
        }
        feedAt(front(1970))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        assertTrue(outcome.poseMeasurements.single().incomplete)
    }

    @Test fun `lowering only the shoulders with hidden knees does not count as a front squat`() {
        val runtime = runtime(1)
        val top = front(150)
        runtime.feed(front(10), front(80), top)
        val lean = front(280, lowered = true)
        val points = (top.points - LEFT_KNEE - RIGHT_KNEE) + mapOf(
            LEFT_SHOULDER to lean.points.getValue(LEFT_SHOULDER),
            RIGHT_SHOULDER to lean.points.getValue(RIGHT_SHOULDER)
        )
        runtime.feed(lean.copy(points = points), lean.copy(timestampMs = 410, points = points), front(540))
        assertEquals(0, runtime.snapshot().totalRepetitions)
        assertEquals(1L, runtime.diagnosticSnapshot().rejections[RepetitionRejection.DEPTH_OR_BEND])
    }

    @Test fun `temporary side-oblique fluctuation during descent does not restart the session`() {
        val runtime = runtime(1)
        runtime.feed(side(10), side(80), side(150))
        val segment = runtime.snapshot().measurementSegmentId
        val lateral = side(300, lowered = true)
        val wider = side(300, lowered = true, width = .09)
        runtime.feed(lateral.copy(points = lateral.points + listOf(RIGHT_SHOULDER, RIGHT_HIP)
            .associateWith(wider.points::getValue)), side(450))
        val state = runtime.snapshot()
        assertEquals(1, state.totalRepetitions)
        val saved = RecordSaveSnapshot.from(checkNotNull(state.outcome)).request
        assertNull(saved.poseMeasurements)
        val row = saved.poseViewMeasurements!!.getAsJsonArray("sets")[0].asJsonObject
            .getAsJsonArray("repetitions")[0].asJsonObject
        assertEquals("UNCONFIRMED", row.get("cameraView").asString)
        assertNotNull(segment)
    }

    @Test fun `temporarily conflicting frontal geometry is not analyzed as a lateral squat`() {
        val runtime = runtime(1)
        runtime.feed(side(10), side(80), side(150))
        val segment = runtime.snapshot().measurementSegmentId
        val conflict = front(260, lowered = true)
        assertNotNull(runtime.onFrame(conflict, runtime.captureInput(conflict.timestampMs)))
        assertNotEquals(segment, runtime.snapshot().measurementSegmentId)
        assertEquals(0, runtime.snapshot().totalRepetitions)
        assertEquals(1L, runtime.diagnosticSnapshot().issues[MeasurementIssue.DIRECTION_CONFLICT])

        runtime.feed(side(360), side(510, lowered = true), side(650))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        assertEquals(CameraView.SIDE, outcome.poseMeasurements.single().deepest?.cameraView)
    }

    @Test fun `sparse direction samples cannot lock a direction across a camera gap`() {
        val monitor = CameraViewMonitor(testQuality)
        monitor.observe(side(10))
        monitor.observe(side(80))
        val afterGap = monitor.observe(side(450))
        assertEquals(CameraView.UNCONFIRMED, afterGap.view)
        assertTrue(afterGap.settling)
        monitor.observe(side(550))
        assertEquals(CameraView.SIDE, monitor.observe(side(650)).view)
    }

    @Test fun `alternating side and oblique observations cannot unlock the frontal direction`() {
        val monitor = CameraViewMonitor(testQuality)
        listOf(10L, 80L, 150L).forEach { monitor.observe(front(it)) }
        monitor.observe(side(300))
        monitor.observe(side(460, width = .09))
        monitor.observe(side(620))
        val switched = monitor.observe(side(780, width = .09))
        assertEquals(CameraView.FRONT, switched.view)
        assertTrue(switched.conflictingDirection)
    }

    @Test fun `side squat waits for the original direction then completes the configured recovery`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = WorkoutSessionRuntime(
            RepetitionWorkoutGoal(ExerciseType.SQUAT, 2, 1), clock,
            RepetitionAnalyzerBinding.squat(testQuality, SquatThresholds.CAMERA_PILOT), 5000, 3000, testQuality
        )
        fun feedAt(frame: PoseFrame) {
            clock.monotonicMs = frame.timestampMs
            runtime.feed(frame)
        }
        runtime.onUserEvent(WorkoutUserEvent.START)
        listOf(100L, 200L, 300L).forEach { feedAt(side(it)) }
        for (ms in 500L..5300L step 200L) feedAt(side(ms))
        feedAt(side(5500, lowered = true))
        feedAt(side(5750))
        assertEquals(1, runtime.snapshot().totalRepetitions)

        listOf(5900L, 6060L, 6220L, 6380L).forEach { feedAt(front(it)) }
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertEquals(1, runtime.snapshot().totalRepetitions)
        for (ms in 6500L..9300L step 200L) feedAt(side(ms))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        feedAt(side(9500))
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        feedAt(side(9700, lowered = true))
        feedAt(side(9950))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(2, outcome.totalRepetitions)
        assertEquals(listOf(CameraView.SIDE, CameraView.SIDE), outcome.poseMeasurements.map { it.deepest?.cameraView })
    }

    @Test fun `lunge and pushup count on the side after leaving a frontal setup with alternating observations`() {
        for (type in listOf(ExerciseType.LUNGE, ExerciseType.PUSH_UP)) {
            val clock = FakeSessionClock().apply { monotonicMs = 0 }
            val binding = if (type == ExerciseType.LUNGE)
                RepetitionAnalyzerBinding.lunge(testQuality, LungeThresholds.CAMERA_PILOT)
            else RepetitionAnalyzerBinding.pushUp(testQuality, PushUpThresholds.CAMERA_PILOT)
            val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(type, 1, 1), clock, binding, 5000, 3000, testQuality)
            runtime.onUserEvent(WorkoutUserEvent.START)
            fun feedAt(pose: PoseFrame) {
                clock.monotonicMs = pose.timestampMs
                runtime.feed(pose)
            }
            fun profile(ms: Long, lowered: Boolean = false, width: Double = .02) =
                if (type == ExerciseType.LUNGE) lunge(ms, lowered, width) else pushUp(ms, lowered, width)

            listOf(100L, 200L, 300L).forEach { feedAt(front(it)) }
            assertEquals(type.name, CameraView.SIDE, runtime.snapshot().readiness?.cameraView)
            assertTrue(type.name, checkNotNull(runtime.snapshot().readiness).awaitingCameraView)
            assertEquals(type.name, 0, runtime.snapshot().totalRepetitions)
            assertEquals(type.name, WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
            feedAt(profile(420))
            feedAt(profile(580, width = .09))
            feedAt(profile(740))
            feedAt(profile(900, width = .09))
            assertEquals(type.name, CameraView.SIDE, runtime.snapshot().readiness?.cameraView)
            assertEquals(type.name, 5, runtime.snapshot().readiness?.remainingSeconds)

            for (ms in 1100L..5900L step 200L) feedAt(profile(ms))
            assertEquals(type.name, WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
            feedAt(profile(6100, lowered = true))
            assertEquals(type.name, 0, runtime.snapshot().totalRepetitions)
            feedAt(profile(6350))
            val outcome = checkNotNull(runtime.snapshot().outcome) { "$type did not count the lateral repetition" }
            assertEquals(type.name, 1, outcome.totalRepetitions)
            assertEquals(type.name, CameraView.SIDE, outcome.poseMeasurements.single().deepest?.cameraView)
        }
    }

    @Test fun `a visible lunge without a tracked knee is diagnosed without changing the count`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(ExerciseType.LUNGE, 2, 1), clock,
            RepetitionAnalyzerBinding.lunge(testQuality, LungeThresholds.CAMERA_PILOT), 0, 0, testQuality)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feedAt(pose: PoseFrame) {
            clock.monotonicMs = pose.timestampMs
            runtime.feed(pose)
        }
        listOf(100L, 200L, 300L).forEach { feedAt(lunge(it, lowered = false, width = .02)) }
        for (ms in listOf(450L, 550L)) {
            val pose = lunge(ms, lowered = true, width = .02)
            feedAt(pose.copy(points = pose.points - setOf(LEFT_KNEE, RIGHT_KNEE)))
        }
        feedAt(lunge(650, lowered = false, width = .02))
        val report = runtime.diagnosticSnapshot()
        assertEquals(0, runtime.snapshot().totalRepetitions)
        assertTrue(report.rejections.isEmpty())
        assertEquals(1, report.unclassifiedMovements)
        assertEquals(listOf(UnclassifiedMovement.JOINT_TRACKING_INCOMPLETE), report.events.mapNotNull { it.unclassifiedMovement })

        feedAt(lunge(800, lowered = true, width = .02))
        feedAt(lunge(1000, lowered = false, width = .02))
        assertEquals(1, runtime.snapshot().totalRepetitions)
        assertEquals(1, runtime.diagnosticSnapshot().unclassifiedMovements)
    }

    @Test fun `lunge keeps measuring when only the far torso widens during descent`() {
        assertProfileRepetitionAcrossMisleadingTorso(ExerciseType.LUNGE)
    }

    @Test fun `pushup keeps measuring when only the far torso widens during descent`() {
        assertProfileRepetitionAcrossMisleadingTorso(ExerciseType.PUSH_UP)
    }

    @Test fun `pushup prepares using the extended arm even when the bent arm has higher confidence`() {
        val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(ExerciseType.PUSH_UP, 1, 1), FakeSessionClock(),
            RepetitionAnalyzerBinding.pushUp(testQuality, PushUpThresholds.CAMERA_PILOT), 0, 0, testQuality)
        runtime.onUserEvent(WorkoutUserEvent.START)
        val bentSide = mapOf(RIGHT_SHOULDER to (.27 to .36), RIGHT_ELBOW to (.37 to .47),
            RIGHT_WRIST to (.27 to .58), RIGHT_HIP to (.48 to .40), RIGHT_ANKLE to (.80 to .46))
        for (ms in listOf(100L, 200L, 300L)) {
            val frame = pushUp(ms, lowered = false, width = .02)
            val points = bentSide.mapValues { (joint, xy) ->
                PoseFrameFixture.point(joint, xy.first.toFloat(), xy.second.toFloat(), 0f, .99f, .99f)
            }
            runtime.feed(frame.copy(points = frame.points + points))
        }
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        runtime.feed(pushUp(450, lowered = true, width = .02), pushUp(650, lowered = false, width = .02))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    private fun assertProfileRepetitionAcrossMisleadingTorso(type: ExerciseType) {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val binding = if (type == ExerciseType.LUNGE)
            RepetitionAnalyzerBinding.lunge(testQuality, LungeThresholds.CAMERA_PILOT)
        else RepetitionAnalyzerBinding.pushUp(testQuality, PushUpThresholds.CAMERA_PILOT)
        val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(type, 1, 1), clock, binding, 0, 3000, testQuality)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feedAt(pose: PoseFrame) {
            clock.monotonicMs = pose.timestampMs
            runtime.feed(pose)
        }
        fun profile(ms: Long, lowered: Boolean = false, width: Double = .02) =
            if (type == ExerciseType.LUNGE) lunge(ms, lowered, width) else pushUp(ms, lowered, width)
        listOf(100L, 200L, 300L).forEach { feedAt(profile(it)) }
        val segment = runtime.snapshot().measurementSegmentId
        for (ms in 430L..950L step 130L) feedAt(profile(ms, lowered = true, width = .22))
        assertEquals(segment, runtime.snapshot().measurementSegmentId)
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        assertEquals(CameraView.SIDE, runtime.snapshot().readiness?.cameraView)
        assertTrue(runtime.diagnosticSnapshot().recoveries.isEmpty())
        feedAt(profile(1080))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1, outcome.totalRepetitions)
        val saved = RecordSaveSnapshot.from(outcome).request
        val rep = saved.poseViewMeasurements!!.getAsJsonArray("sets").single().asJsonObject
            .getAsJsonArray("repetitions").single().asJsonObject
        assertEquals("UNCONFIRMED", rep.get("cameraView").asString)
        assertTrue(rep.get("lowest").isJsonNull)
    }

    @Test fun `lunge and pushup keep both sets after returning from a frontal view mid set`() {
        for (type in listOf(ExerciseType.LUNGE, ExerciseType.PUSH_UP)) {
            val clock = FakeSessionClock().apply { monotonicMs = 0 }
            val binding = if (type == ExerciseType.LUNGE)
                RepetitionAnalyzerBinding.lunge(testQuality, LungeThresholds.CAMERA_PILOT)
            else RepetitionAnalyzerBinding.pushUp(testQuality, PushUpThresholds.CAMERA_PILOT)
            val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(type, 3, 2), clock, binding, 0, 3000, testQuality)
            runtime.onUserEvent(WorkoutUserEvent.START)
            fun feedAt(pose: PoseFrame) {
                clock.monotonicMs = pose.timestampMs
                runtime.feed(pose)
            }
            fun profile(ms: Long, lowered: Boolean = false) =
                if (type == ExerciseType.LUNGE) lunge(ms, lowered, .02) else pushUp(ms, lowered, .02)
            listOf(100L, 200L, 300L).forEach { feedAt(profile(it)) }
            feedAt(profile(450, lowered = true))
            feedAt(profile(650))
            feedAt(profile(800, lowered = true))
            feedAt(profile(1000))
            assertEquals(type.name, 2, runtime.snapshot().totalRepetitions)
            listOf(1150L, 1310L, 1470L, 1630L).forEach { feedAt(front(it)) }
            assertEquals(type.name, WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
            listOf(1800L, 1960L, 2120L, 2280L).forEach { feedAt(profile(it)) }
            for (ms in 2480L..5280L step 200L) feedAt(profile(ms))
            assertEquals(type.name, WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
            feedAt(profile(5450, lowered = true))
            feedAt(profile(5650))
            assertEquals(type.name, listOf(3), runtime.snapshot().completedSetRepetitions)
            assertEquals(type.name, WorkoutSessionProgress.RESTING, runtime.snapshot().progress)

            runtime.onUserEvent(WorkoutUserEvent.START_NEXT_SET)
            feedAt(profile(6000))
            for (ms in listOf(6150L, 6500L, 6850L)) {
                feedAt(profile(ms, lowered = true))
                feedAt(profile(ms + 200))
            }
            val outcome = checkNotNull(runtime.snapshot().outcome) { "$type did not complete both sets" }
            assertEquals(type.name, listOf(3, 3), outcome.completedSetRepetitions)
            assertEquals(type.name, 6, outcome.totalRepetitions)
            assertEquals(type.name, 6, outcome.poseMeasurements.size)
            assertEquals(type.name, 0, runtime.diagnosticSnapshot().unclassifiedMovements)
        }
    }

    @Test fun `front pushup torso is recognized before the ankles become visible`() {
        val view = CameraViewMonitor(testQuality)
        val joints = mapOf(LEFT_SHOULDER to (.43 to .29), RIGHT_SHOULDER to (.58 to .29),
            LEFT_HIP to (.46 to .38), RIGHT_HIP to (.54 to .38))
        view.observe(frame(10, joints))
        view.observe(frame(80, joints))
        assertEquals(CameraView.FRONT, view.observe(frame(150, joints)).view)
    }

    @Test fun `even a brief no-pose result waits for a fresh starting posture without changing the direction`() {
        val clock = FakeSessionClock()
        val runtime = runtime(2, clock)
        runtime.feed(side(10), side(80), side(150))
        val segment = runtime.snapshot().measurementSegmentId
        clock.advance(240)
        runtime.feed(side(390).copy(points = emptyMap()))
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        assertNotEquals(segment, runtime.snapshot().measurementSegmentId)
        assertEquals(CameraView.SIDE, runtime.snapshot().readiness?.cameraView)
        clock.advance(150)
        runtime.feed(side(540), side(680, lowered = true), side(820))
        assertEquals(1, runtime.snapshot().totalRepetitions)
    }

    @Test fun `plank pauses on a genuine turn and keeps the credited side hold`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val config = PlankSessionConfig(PlankWorkoutGoal(1_000, 1), PlankThresholds.CAMERA_PILOT,
            PlankSessionConfig.CAMERA_MAX_OBSERVATION_GAP_MS)
        val runtime = PlankHoldRuntime(clock, PlankAnalyzer(testQuality, config.thresholds), config, 0, 0, testQuality)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feed(time: Long, width: Double) {
            clock.monotonicMs = time
            val frame = plank(time, width)
            runtime.onFrame(frame, runtime.captureInput(time))
        }
        listOf(150L, 280L, 450L).forEach { feed(it, .02) }
        assertEquals(300L, runtime.snapshot().acceptedHoldDurationMs)
        listOf(530L, 710L, 890L, 1070L).forEach { feed(it, .21) }
        assertEquals(300L, runtime.snapshot().acceptedHoldDurationMs)
        assertEquals(WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
        listOf(1200L, 1400L, 1600L, 1800L, 2000L).forEach { feed(it, .02) }
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1_000L, outcome.timing?.activeMs)
        val saved = RecordSaveSnapshot.from(outcome).request
        assertEquals(1_000L, saved.holdDurationMs)
        val set = saved.poseViewMeasurements!!.getAsJsonArray("sets")[0].asJsonObject
        assertEquals("SIDE", set.get("cameraView").asString)
    }

    @Test fun `plank time does not bridge a frame with conflicting direction`() {
        val config = PlankSessionConfig(PlankWorkoutGoal(1_000, 1), PlankThresholds.CAMERA_PILOT,
            PlankSessionConfig.CAMERA_MAX_OBSERVATION_GAP_MS)
        val runtime = PlankHoldRuntime(FakeSessionClock(), PlankAnalyzer(testQuality, config.thresholds),
            config, 0, 0, testQuality)
        runtime.onUserEvent(WorkoutUserEvent.START)
        for (ms in listOf(150L, 280L)) {
            val frame = plank(ms, .02)
            runtime.onFrame(frame, runtime.captureInput(ms))
        }
        assertEquals(130L, runtime.snapshot().acceptedHoldDurationMs)
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, runtime.onFrame(plank(350, .21), runtime.captureInput(350))?.trackingStatus)
        runtime.onFrame(plank(420, .02), runtime.captureInput(420))
        assertEquals(130L, runtime.snapshot().acceptedHoldDurationMs)
        runtime.onFrame(plank(490, .02), runtime.captureInput(490))
        assertEquals(200L, runtime.snapshot().acceptedHoldDurationMs)
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
    }

    @Test fun `plank keeps measuring with fixed elbows and ankles despite unstable far torso width`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val config = PlankSessionConfig(PlankWorkoutGoal(1_000, 1), PlankThresholds.CAMERA_PILOT,
            PlankSessionConfig.CAMERA_MAX_OBSERVATION_GAP_MS)
        val runtime = PlankHoldRuntime(clock, PlankAnalyzer(testQuality, config.thresholds), config, 0, 0, testQuality)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feedAt(frame: PoseFrame) {
            clock.monotonicMs = frame.timestampMs
            runtime.onFrame(frame, runtime.captureInput(frame.timestampMs))
        }
        for (ms in listOf(300L, 420L)) feedAt(plank(ms, .02))
        assertEquals(120L, runtime.snapshot().acceptedHoldDurationMs)
        for (ms in 550L..1070L step 130L) {
            val frame = plank(ms, .02)
            val wider = plank(ms, .21)
            // The far arm is hidden. The same fully visible side still verifies the hold.
            val points = (frame.points - RIGHT_WRIST) + listOf(RIGHT_SHOULDER, RIGHT_HIP)
                .associateWith(wider.points::getValue)
            feedAt(frame.copy(points = points))
        }
        assertEquals(CameraView.SIDE, runtime.snapshot().readiness?.cameraView)
        assertEquals(770L, runtime.snapshot().acceptedHoldDurationMs)
        feedAt(plank(1200, .02))
        feedAt(plank(1330, .02))
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(1_000L, outcome.acceptedHoldDurationMs)
        assertEquals(CameraView.MIXED, outcome.poseMeasurements.single().cameraView)
    }

    @Test fun `plank starts its hold only after correcting direction and completing preparation`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val config = PlankSessionConfig(PlankWorkoutGoal(3_000, 1), PlankThresholds.CAMERA_PILOT,
            PlankSessionConfig.CAMERA_MAX_OBSERVATION_GAP_MS)
        val runtime = PlankHoldRuntime(clock, PlankAnalyzer(testQuality, config.thresholds), config, 5000, 3000, testQuality)
        runtime.onUserEvent(WorkoutUserEvent.START)
        fun feedAt(ms: Long, width: Double) {
            clock.monotonicMs = ms
            runtime.onFrame(plank(ms, width), runtime.captureInput(ms))
        }
        listOf(100L, 200L, 300L).forEach { feedAt(it, .21) }
        assertEquals(CameraView.SIDE, runtime.snapshot().readiness?.cameraView)
        assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)
        for (ms in 500L..900L step 200L) feedAt(ms, .21)
        assertTrue(checkNotNull(runtime.snapshot().readiness).awaitingCameraView)
        for (ms in 1100L..6100L step 200L) feedAt(ms, .02)
        assertEquals(WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
        assertEquals(0L, runtime.snapshot().acceptedHoldDurationMs)
        for (ms in 6300L..9100L step 200L) feedAt(ms, .02)
        assertEquals(3_000L, runtime.snapshot().acceptedHoldDurationMs)
        assertEquals(WorkoutSessionProgress.FINISHED, runtime.snapshot().progress)
    }

    @Test fun `repetition exercise time excludes preparation idle and disappearance for fast and slow motions`() {
        val repetitionModes = listOf(ExerciseType.SQUAT to CameraView.FRONT, ExerciseType.SQUAT to CameraView.SIDE,
            ExerciseType.LUNGE to CameraView.SIDE, ExerciseType.PUSH_UP to CameraView.SIDE)
        for ((type, view) in repetitionModes) {
            val clock = FakeSessionClock().apply { monotonicMs = 0 }
            val binding = when (type) {
                ExerciseType.SQUAT -> RepetitionAnalyzerBinding.squat(testQuality, SquatThresholds.CAMERA_PILOT)
                ExerciseType.LUNGE -> RepetitionAnalyzerBinding.lunge(testQuality, LungeThresholds.CAMERA_PILOT)
                ExerciseType.PUSH_UP -> RepetitionAnalyzerBinding.pushUp(testQuality, PushUpThresholds.CAMERA_PILOT)
                ExerciseType.PLANK -> error("Plank uses a hold goal")
            }
            val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(type, 3, 1), clock, binding,
                5000, 3000, testQuality, view.takeIf { type == ExerciseType.SQUAT })
            runtime.onUserEvent(WorkoutUserEvent.START)
            fun feedAt(ms: Long, lowered: Boolean = false, missing: Boolean = false) {
                clock.monotonicMs = ms
                val pose = when (type) {
                    ExerciseType.SQUAT -> if (view == CameraView.FRONT) front(ms, lowered) else side(ms, lowered)
                    ExerciseType.LUNGE -> lunge(ms, lowered, .02)
                    ExerciseType.PUSH_UP -> pushUp(ms, lowered, .02)
                    ExerciseType.PLANK -> error("Plank uses a hold goal")
                }
                runtime.feed(if (missing) pose.copy(points = emptyMap()) else pose)
            }
            for (ms in 100L..5500L step 200L) feedAt(ms)
            assertEquals(type.name, WorkoutSessionProgress.MEASURING, runtime.snapshot().progress)
            assertEquals(type.name, 0L, runtime.snapshot().activeExerciseMs)
            feedAt(5630, lowered = true)
            feedAt(5770)
            assertEquals(type.name, 1, runtime.snapshot().totalRepetitions)
            assertEquals(type.name, 140L, runtime.snapshot().activeExerciseMs)
            for (ms in 6070L..8170L step 300L) feedAt(ms, lowered = true)
            feedAt(8470)
            assertEquals(type.name, 2, runtime.snapshot().totalRepetitions)
            assertEquals(type.name, 2540L, runtime.snapshot().activeExerciseMs)
            feedAt(8700, lowered = true)
            feedAt(8830, missing = true)
            assertEquals(type.name, WorkoutSessionProgress.PREPARING, runtime.snapshot().progress)
            assertEquals(type.name, 2540L, runtime.snapshot().activeExerciseMs)
            feedAt(9000)
            feedAt(9130, lowered = true)
            feedAt(9270)
            val outcome = checkNotNull(runtime.snapshot().outcome) { "${type.name} did not resume its count" }
            assertEquals(type.name, 3, outcome.totalRepetitions)
            assertEquals(type.name, 2680L, outcome.timing?.activeMs)
            assertEquals(type.name, 9270L, outcome.timing?.elapsedMs)
        }
    }

    @Test fun `rest and manual pause preserve active time and are separate in saved timing`() {
        val clock = FakeSessionClock().apply { monotonicMs = 0 }
        val runtime = WorkoutSessionRuntime(RepetitionWorkoutGoal(ExerciseType.SQUAT, 1, 2), clock,
            RepetitionAnalyzerBinding.squat(testQuality, SquatThresholds.CAMERA_PILOT), 0, 0, testQuality,
            CameraView.SIDE)
        fun feedAt(time: Long, lowered: Boolean = false) {
            clock.monotonicMs = time
            runtime.feed(side(time, lowered))
        }
        runtime.onUserEvent(WorkoutUserEvent.START)
        feedAt(100)
        feedAt(230, lowered = true)
        feedAt(370)
        assertEquals(WorkoutSessionProgress.RESTING, runtime.snapshot().progress)
        clock.monotonicMs = 2370
        assertEquals(140L, runtime.snapshot().activeExerciseMs)
        runtime.onUserEvent(WorkoutUserEvent.START_NEXT_SET)
        feedAt(2500)
        feedAt(2630, lowered = true)
        runtime.onUserEvent(WorkoutUserEvent.PAUSE)
        clock.monotonicMs = 3630
        assertEquals(140L, runtime.snapshot().activeExerciseMs)
        runtime.onUserEvent(WorkoutUserEvent.RESUME)
        feedAt(3760)
        feedAt(3890, lowered = true)
        feedAt(4030)
        val outcome = checkNotNull(runtime.snapshot().outcome)
        assertEquals(listOf(1, 1), outcome.completedSetRepetitions)
        assertEquals(280L, outcome.timing?.activeMs)
        assertEquals(2280L, outcome.timing?.activeWithRestMs)
    }

    private fun runtime(goal: Int, clock: FakeSessionClock = FakeSessionClock(), selectedView: CameraView? = null) = WorkoutSessionRuntime(
        RepetitionWorkoutGoal(ExerciseType.SQUAT, goal, 1), clock,
        RepetitionAnalyzerBinding.squat(testQuality, SquatThresholds.CAMERA_PILOT), 0, 0, testQuality, selectedView
    ).also { it.onUserEvent(WorkoutUserEvent.START) }

    private fun WorkoutSessionRuntime.feed(vararg frames: PoseFrame) {
        frames.forEach { onFrame(it, captureInput(it.timestampMs)) }
    }

    private fun front(time: Long, lowered: Boolean = false, drop: Double = .14, footShift: Double = 0.0): PoseFrame {
        val y = if (lowered) drop else 0.0
        return frame(time, mapOf(LEFT_SHOULDER to (.39 to .24+y), RIGHT_SHOULDER to (.61 to .24+y),
            LEFT_HIP to (.40 to .43+y), RIGHT_HIP to (.60 to .43+y),
            LEFT_KNEE to ((if (lowered) .44 else .38) to .65), RIGHT_KNEE to (.62 to .65),
            LEFT_ANKLE to ((.38+footShift) to .86), RIGHT_ANKLE to (.62 to .86)))
    }

    private fun movedFront(time: Long, lowered: Boolean = false): PoseFrame = front(time, lowered).let { pose ->
        pose.copy(points = pose.points.mapValues { (_, point) ->
            point.copy(x = .57f + (point.x - .50f) * 1.18f, y = .87f + (point.y - .87f) * 1.18f)
        })
    }

    private fun narrowFrontTorso(frame: PoseFrame, factor: Float = .45f) = frame.copy(points = frame.points.mapValues { (joint, point) ->
        if (joint in setOf(LEFT_SHOULDER, RIGHT_SHOULDER, LEFT_HIP, RIGHT_HIP))
            point.copy(x = .5f + (point.x - .5f) * factor) else point
    })

    private fun withFootMarkers(frame: PoseFrame): PoseFrame {
        fun marker(landmark: PoseLandmark, ankle: PoseLandmark, dx: Float, dy: Float) =
            frame.points.getValue(ankle).let { landmark to it.copy(landmark = landmark, x = it.x + dx, y = it.y + dy) }
        return frame.copy(points = frame.points + mapOf(
            marker(LEFT_HEEL, LEFT_ANKLE, .01f, .03f), marker(LEFT_FOOT_INDEX, LEFT_ANKLE, -.02f, .07f),
            marker(RIGHT_HEEL, RIGHT_ANKLE, -.01f, .03f), marker(RIGHT_FOOT_INDEX, RIGHT_ANKLE, .02f, .07f)
        ))
    }

    private fun side(time: Long, lowered: Boolean = false, width: Double = .02): PoseFrame {
        val (shoulder, hip, knee) = if (lowered) Triple(.40 to .35, .36 to .56, .55 to .65)
            else Triple(.50 to .24, .50 to .44, .50 to .65)
        fun offset(point: Pair<Double, Double>) = (point.first + width) to point.second
        return frame(time, mapOf(LEFT_SHOULDER to shoulder, RIGHT_SHOULDER to offset(shoulder),
            LEFT_HIP to hip, RIGHT_HIP to offset(hip), LEFT_KNEE to knee, RIGHT_KNEE to offset(knee),
            LEFT_ANKLE to (.50 to .86), RIGHT_ANKLE to offset(.50 to .86)))
    }

    private fun plank(time: Long, width: Double): PoseFrame {
        val left = listOf(LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE)
        val right = listOf(RIGHT_SHOULDER, RIGHT_ELBOW, RIGHT_WRIST, RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE)
        val joints = listOf(.20 to .40, .20 to .52, .30 to .52, .43 to .40, .63 to .40, .83 to .40)
        return frame(time, (left.zip(joints) + right.zip(joints.map { (x, y) -> (x + width) to y })).toMap())
    }

    private fun lunge(time: Long, lowered: Boolean, width: Double): PoseFrame {
        val hipY = if (lowered) .55 else .42
        val shoulderY = if (lowered) .36 else .23
        return frame(time, mapOf(
            LEFT_SHOULDER to (.53 to shoulderY), RIGHT_SHOULDER to (.53 + width to shoulderY),
            LEFT_HIP to (.55 to hipY), RIGHT_HIP to (.55 + width to hipY),
            LEFT_KNEE to if (lowered) (.39 to .60) else (.50 to .63), LEFT_ANKLE to (.45 to .85),
            RIGHT_KNEE to if (lowered) (.58 to .78) else (.64 to .63), RIGHT_ANKLE to (.68 to .85)
        ))
    }

    private fun pushUp(time: Long, lowered: Boolean, width: Double): PoseFrame {
        val shoulder = if (lowered) .30 to .48 else .25 to .36
        val hip = if (lowered) .49 to .47 else .46 to .40
        return frame(time, mapOf(
            LEFT_SHOULDER to shoulder, RIGHT_SHOULDER to (shoulder.first + width to shoulder.second),
            LEFT_HIP to hip, RIGHT_HIP to (hip.first + width to hip.second),
            LEFT_ELBOW to if (lowered) .225 to .50 else .25 to .47,
            LEFT_WRIST to (.25 to .58), LEFT_ANKLE to (.78 to .46)
        ))
    }

    private fun frame(time: Long, points: Map<PoseLandmark, Pair<Double, Double>>) =
        PoseFrameFixture.frame(time, points.mapValues { (landmark, xy) ->
            PoseFrameFixture.point(landmark, xy.first.toFloat(), xy.second.toFloat(), 0f, .9f, .9f)
        }, 1000, 1000)
}
