package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityEvaluator
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.RepetitionRejection
import com.scare.app.analysis.lunge.LungePoseRequirements
import com.scare.app.analysis.plank.PlankPoseRequirements
import com.scare.app.analysis.pushup.PushUpPoseRequirements
import com.scare.app.analysis.squat.SquatPoseRequirements
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.pose.PoseLandmark
import com.scare.app.session.WorkoutSessionProgress

internal enum class MeasurementIssue {
    AWAITING_FRAME, CHECKING_DIRECTION, DIRECTION_CONFLICT, SIDE_VIEW_REQUIRED,
    NO_PERSON, JOINTS_UNCLEAR, FOOT_SUPPORT_UNCLEAR, START_POSITION, HOLD_POSITION
}

internal enum class RecoveryTrigger {
    CAMERA_TIMEOUT, DIRECTION_CHANGED, TRACKING_LOST, HOLD_LOST, ANALYSIS_SEQUENCE
}

internal data class MeasurementEvent(
    val elapsedMs: Long,
    val acceptedRepetitions: Int? = null,
    val rejection: RepetitionRejection? = null,
    val recovery: RecoveryTrigger? = null,
    val unclassifiedMovement: UnclassifiedMovement? = null,
    val unclearJoints: List<PoseLandmark> = emptyList(),
    val direction: Pair<CameraView, CameraView>? = null
)

internal data class TimingSummary(val count: Long, val p95UpperMs: Long?, val maxMs: Long?, val over450Ms: Long)

internal data class WorkoutDiagnosticSnapshot(
    val exercise: ExerciseType,
    val progress: WorkoutSessionProgress,
    val view: CameraView?,
    val issue: MeasurementIssue?,
    val unclearJoints: List<PoseLandmark>,
    val captures: Long,
    val callbacks: Long,
    val callbackLag: TimingSummary,
    val frameGap: TimingSummary,
    val issues: Map<MeasurementIssue, Long>,
    val rejections: Map<RepetitionRejection, Long>,
    val recoveries: Map<RecoveryTrigger, Long>,
    val events: List<MeasurementEvent>,
    val timeToFirstMeasurementMs: Long?,
    val unclassifiedMovements: Int,
    val acceptedRepetitions: Int? = null,
    val acceptedHoldMs: Long? = null,
    val selectedView: CameraView? = null,
    val repetitionsWithHeelLift: Int = 0
)

/** Owned under the session runtime lock. No images, coordinates, user IDs or wall-clock dates. */
internal class WorkoutDiagnostics(
    private val exercise: ExerciseType,
    private val quality: PoseQualityThresholds?
) {
    private val captureSequences = LongArray(64) { -1L }
    private val captureTimes = LongArray(64)
    private val callbackLag = Timings()
    private val frameGap = Timings()
    private val issues = linkedMapOf<MeasurementIssue, Long>()
    private val rejections = linkedMapOf<RepetitionRejection, Long>()
    private val recoveries = linkedMapOf<RecoveryTrigger, Long>()
    private val events = ArrayDeque<MeasurementEvent>()
    private var lastSegment: Long? = null
    private var lastFrameMs = 0L
    private var firstCaptureAt: Long? = null
    private var timeToFirstMeasurementMs: Long? = null
    private var captures = 0L
    private var callbacks = 0L
    private var unclassifiedMovements = 0
    private var repetitionsWithHeelLift = 0
    private var issue: MeasurementIssue? = MeasurementIssue.AWAITING_FRAME
    private var unclearJoints = emptyList<PoseLandmark>()

    fun capture(token: PoseInputToken, nowMs: Long) {
        if (firstCaptureAt == null) firstCaptureAt = nowMs
        captures++
        val slot = slot(token)
        captureSequences[slot] = token.sequenceNumber
        captureTimes[slot] = nowMs
    }

    fun received(token: PoseInputToken, nowMs: Long) {
        callbacks++
        val slot = slot(token)
        if (captureSequences[slot] == token.sequenceNumber) callbackLag.add(nowMs - captureTimes[slot])
        if (lastSegment == token.measurementSegmentId) frameGap.add(token.timestampMs - lastFrameMs)
        lastSegment = token.measurementSegmentId
        lastFrameMs = token.timestampMs
    }

    fun directionSettling(conflicting: Boolean) = setIssue(
        if (conflicting) MeasurementIssue.DIRECTION_CONFLICT else MeasurementIssue.CHECKING_DIRECTION
    )

    fun startedMeasuring(nowMs: Long) {
        if (timeToFirstMeasurementMs == null) timeToFirstMeasurementMs = elapsed(nowMs)
    }

    fun observe(frame: PoseFrame, view: CameraView?, status: PoseTrackingStatus,
        preparing: Boolean, ready: Boolean, waitingForFootSupport: Boolean = false) {
        val current = when {
            view == CameraView.FRONT && exercise != ExerciseType.SQUAT -> MeasurementIssue.SIDE_VIEW_REQUIRED
            status == PoseTrackingStatus.NO_POSE -> MeasurementIssue.NO_PERSON
            waitingForFootSupport -> MeasurementIssue.FOOT_SUPPORT_UNCLEAR
            status != PoseTrackingStatus.TRACKING -> MeasurementIssue.JOINTS_UNCLEAR
            !ready && exercise == ExerciseType.PLANK -> MeasurementIssue.HOLD_POSITION
            !ready && preparing -> MeasurementIssue.START_POSITION
            else -> null
        }
        setIssue(current)
        if (current == MeasurementIssue.JOINTS_UNCLEAR || current == MeasurementIssue.FOOT_SUPPORT_UNCLEAR) {
            unclearJoints = unclearJoints(frame, view)
        }
    }

    fun repetition(nowMs: Long, accepted: Int, rejection: RepetitionRejection?, heelLift: Boolean = false) {
        if (accepted > 0) {
            if (heelLift) repetitionsWithHeelLift += accepted
            add(MeasurementEvent(elapsed(nowMs), acceptedRepetitions = accepted))
        } else if (rejection != null) {
            rejections.increment(rejection)
            add(MeasurementEvent(elapsed(nowMs), rejection = rejection))
        }
    }

    fun recovery(nowMs: Long, trigger: RecoveryTrigger, direction: Pair<CameraView, CameraView>? = null) {
        recoveries.increment(trigger)
        val missedJoints = if (trigger == RecoveryTrigger.TRACKING_LOST) unclearJoints else emptyList()
        add(MeasurementEvent(elapsed(nowMs), recovery = trigger, unclearJoints = missedJoints, direction = direction))
    }

    fun unclassifiedMovement(nowMs: Long, reason: UnclassifiedMovement) {
        unclassifiedMovements++
        add(MeasurementEvent(elapsed(nowMs), unclassifiedMovement = reason))
    }

    fun snapshot(progress: WorkoutSessionProgress, view: CameraView?, repetitions: Int? = null,
        holdMs: Long? = null) = WorkoutDiagnosticSnapshot(
        exercise, progress, view, issue, unclearJoints.toList(), captures, callbacks,
        callbackLag.summary(), frameGap.summary(), issues.toMap(), rejections.toMap(),
        recoveries.toMap(), events.toList(), timeToFirstMeasurementMs, unclassifiedMovements, repetitions, holdMs,
        repetitionsWithHeelLift = repetitionsWithHeelLift
    )

    private fun setIssue(value: MeasurementIssue?) {
        issue = value
        if (value != null) issues.increment(value)
        unclearJoints = emptyList()
    }

    private fun unclearJoints(frame: PoseFrame, view: CameraView?): List<PoseLandmark> {
        val thresholds = quality ?: return emptyList()
        val options = when (exercise) {
            ExerciseType.SQUAT -> if (view == CameraView.FRONT)
                listOf(SquatPoseRequirements.frontMovement)
            else listOf(SquatPoseRequirements.leftSide, SquatPoseRequirements.rightSide)
            ExerciseType.LUNGE -> listOf(LungePoseRequirements.requiredLandmarks)
            ExerciseType.PUSH_UP -> listOf(PushUpPoseRequirements.leftSide, PushUpPoseRequirements.rightSide)
            ExerciseType.PLANK -> listOf(PlankPoseRequirements.leftSide, PlankPoseRequirements.rightSide)
        }
        return options.map { required ->
            required.filter { PoseQualityEvaluator.evaluate(frame, setOf(it), thresholds) != PoseTrackingStatus.TRACKING }
        }.minBy { it.size }
    }

    private fun add(event: MeasurementEvent) {
        if (events.size == 16) events.removeFirst()
        events.addLast(event)
    }

    private fun elapsed(nowMs: Long) = nowMs - (firstCaptureAt ?: nowMs)
    private fun slot(token: PoseInputToken) = (token.sequenceNumber % captureTimes.size).toInt()
    private fun <T> MutableMap<T, Long>.increment(key: T) { this[key] = (this[key] ?: 0L) + 1L }

    /** Fixed-size 10 ms buckets. The last bucket covers timings above two seconds. */
    private class Timings {
        private val buckets = LongArray(201)
        private var count = 0L
        private var max = 0L
        private var over450 = 0L

        fun add(ms: Long) {
            if (ms < 0) return
            val index = ((ms.coerceAtMost(2_000) + 9) / 10).toInt()
            buckets[index]++
            count++
            max = maxOf(max, ms)
            if (ms > 450L) over450++
        }

        fun summary(): TimingSummary {
            if (count == 0L) return TimingSummary(0, null, null, 0)
            val target = count - count / 20
            var cumulative = 0L
            for (index in buckets.indices) {
                cumulative += buckets[index]
                if (cumulative >= target) return TimingSummary(count,
                    if (index == buckets.lastIndex) max else minOf(index * 10L, max), max, over450)
            }
            error("Invalid timing sample count")
        }
    }
}
