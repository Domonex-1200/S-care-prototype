package com.scare.app.analysis.squat

import com.scare.app.analysis.common.AngleCalculator
import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.ExerciseAnalyzer
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.MeasuredSide
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.analysis.common.PoseQualityEvaluator
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PostureFeedback
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import kotlin.math.abs
import kotlin.math.atan2

class SquatAnalyzer(
    private val poseQualityThresholds: PoseQualityThresholds,
    private val thresholds: SquatThresholds = SquatThresholds.INITIAL
) : ExerciseAnalyzer {

    override val exerciseType: ExerciseType =
        ExerciseType.SQUAT

    private var currentPhase: SquatPhase =
        SquatPhase.TOP

    private var repetitionCount: Int = 0

    private var isReadyForRepetition: Boolean = false

    private var selectedSide: SquatSide? = null

    override fun analyze(frame: PoseFrame): FrameAnalysisResult = analyze(frame, null)

    internal fun analyze(frame: PoseFrame, measure: ((PoseAngleSample) -> Unit)?): FrameAnalysisResult {

        if (frame.points.isEmpty()) {
            return trackingFailureResult(
                frame = frame,
                trackingStatus = PoseTrackingStatus.NO_POSE
            )
        }

        val side =
            selectedSide
                ?: selectInitialSide(frame)
                ?: return trackingFailureResult(
                    frame = frame,
                    trackingStatus =
                        PoseTrackingStatus.LOW_CONFIDENCE
                )

        val trackingStatus =
            PoseQualityEvaluator.evaluate(
                frame = frame,
                requiredLandmarks =
                    SquatPoseRequirements.forSide(side),
                thresholds = poseQualityThresholds
            )

        if (
            trackingStatus !=
            PoseTrackingStatus.TRACKING
        ) {
            return trackingFailureResult(
                frame = frame,
                trackingStatus = trackingStatus
            )
        }

        if (selectedSide == null) {
            selectedSide = side
        }

        val angles =
            calculateAngles(
                frame = frame,
                side = side
            )
                ?: return trackingFailureResult(
                    frame = frame,
                    trackingStatus =
                        PoseTrackingStatus.LOW_CONFIDENCE
                )

        measure?.invoke(PoseAngleSample(frame.timestampMs, mapOf(
            PoseAngle.KNEE to angles.kneeAngle,
            PoseAngle.HIP to angles.hipAngle,
            PoseAngle.TRUNK_INCLINATION to angles.trunkInclination,
            PoseAngle.SHANK_INCLINATION to angles.shankInclination
        ), MeasuredSide.valueOf(side.name), PoseAngle.KNEE))

        val kneeAngle =
            angles.kneeAngle

        if (!isReadyForRepetition) {

            if (
                kneeAngle >=
                thresholds.kneeTopMinDeg
            ) {
                isReadyForRepetition = true
                currentPhase = SquatPhase.TOP
            }

            return FrameAnalysisResult(
                exerciseType = exerciseType,
                timestampMs = frame.timestampMs,
                trackingStatus =
                    PoseTrackingStatus.TRACKING,
                phase =
                    if (isReadyForRepetition) {
                        currentPhase
                    } else {
                        null
                    },
                repetitionCount = repetitionCount,
                holdDurationMs = null,
                feedback = emptyList()
            )
        }

        val previousPhase =
            currentPhase

        updatePhase(
            kneeAngle = kneeAngle
        )

        val feedback =
            evaluateFeedback(
                previousPhase = previousPhase,
                currentPhase = currentPhase,
                angles = angles
            )

        return FrameAnalysisResult(
            exerciseType = exerciseType,
            timestampMs = frame.timestampMs,
            trackingStatus =
                PoseTrackingStatus.TRACKING,
            phase = currentPhase,
            repetitionCount = repetitionCount,
            holdDurationMs = null,
            feedback = feedback
        )
    }

    override fun reset() {
        currentPhase = SquatPhase.TOP
        repetitionCount = 0
        isReadyForRepetition = false
        selectedSide = null
    }

    private fun selectInitialSide(
        frame: PoseFrame
    ): SquatSide? {

        val leftStatus =
            PoseQualityEvaluator.evaluate(
                frame = frame,
                requiredLandmarks =
                    SquatPoseRequirements.leftSide,
                thresholds = poseQualityThresholds
            )

        val rightStatus =
            PoseQualityEvaluator.evaluate(
                frame = frame,
                requiredLandmarks =
                    SquatPoseRequirements.rightSide,
                thresholds = poseQualityThresholds
            )

        val leftTracking =
            leftStatus ==
                    PoseTrackingStatus.TRACKING

        val rightTracking =
            rightStatus ==
                    PoseTrackingStatus.TRACKING

        return when {
            leftTracking && !rightTracking ->
                SquatSide.LEFT

            rightTracking && !leftTracking ->
                SquatSide.RIGHT

            leftTracking && rightTracking -> {
                val leftScore =
                    sideConfidenceScore(
                        frame = frame,
                        side = SquatSide.LEFT
                    )

                val rightScore =
                    sideConfidenceScore(
                        frame = frame,
                        side = SquatSide.RIGHT
                    )

                if (rightScore > leftScore) {
                    SquatSide.RIGHT
                } else {
                    SquatSide.LEFT
                }
            }

            else -> null
        }
    }

    private fun sideConfidenceScore(
        frame: PoseFrame,
        side: SquatSide
    ): Double {

        val values =
            SquatPoseRequirements
                .forSide(side)
                .flatMap { landmark ->

                    val point =
                        frame.points[landmark]
                            ?: return@flatMap emptyList()

                    buildList {
                        point.visibility?.let {
                            add(it.toDouble())
                        }

                        point.presence?.let {
                            add(it.toDouble())
                        }
                    }
                }

        return if (values.isEmpty()) {
            0.0
        } else {
            values.average()
        }
    }

    private fun updatePhase(
        kneeAngle: Double
    ) {
        when (currentPhase) {

            SquatPhase.TOP -> {
                if (
                    kneeAngle <
                    thresholds.kneeTopMinDeg
                ) {
                    currentPhase =
                        SquatPhase.DESCENDING
                }
            }

            SquatPhase.DESCENDING -> {
                when {
                    kneeAngle <=
                            thresholds.kneeBottomMaxDeg -> {
                        currentPhase =
                            SquatPhase.BOTTOM
                    }

                    kneeAngle >=
                            thresholds.kneeTopMinDeg -> {
                        currentPhase =
                            SquatPhase.TOP
                    }
                }
            }

            SquatPhase.BOTTOM -> {
                if (
                    kneeAngle >
                    thresholds.kneeBottomMaxDeg
                ) {
                    currentPhase =
                        SquatPhase.ASCENDING
                }
            }

            SquatPhase.ASCENDING -> {
                when {
                    kneeAngle >=
                            thresholds.kneeTopMinDeg -> {

                        repetitionCount += 1

                        currentPhase =
                            SquatPhase.TOP
                    }

                    kneeAngle <=
                            thresholds.kneeBottomMaxDeg -> {

                        currentPhase =
                            SquatPhase.BOTTOM
                    }
                }
            }
        }
    }

    private fun evaluateFeedback(
        previousPhase: SquatPhase,
        currentPhase: SquatPhase,
        angles: SquatAngles
    ): List<PostureFeedback> {

        val feedback =
            mutableListOf<PostureFeedback>()

        if (
            previousPhase ==
            SquatPhase.DESCENDING &&
            currentPhase ==
            SquatPhase.TOP
        ) {
            feedback +=
                PostureFeedback(
                    code =
                        SquatFeedbackCode.TOO_SHALLOW,
                    severity =
                        FeedbackSeverity.WARNING,
                    target = BodyPart.KNEE
                )
        }

        if (
            currentPhase ==
            SquatPhase.BOTTOM
        ) {
            val trunkSeverity =
                when {
                    angles.trunkShankDifference >
                            thresholds
                                .trunkShankWarningMaxDiffDeg -> {
                        FeedbackSeverity.ERROR
                    }

                    angles.trunkShankDifference >
                            thresholds
                                .trunkShankGoodMaxDiffDeg -> {
                        FeedbackSeverity.WARNING
                    }

                    else -> null
                }

            if (trunkSeverity != null) {
                feedback +=
                    PostureFeedback(
                        code =
                            SquatFeedbackCode
                                .EXCESSIVE_TRUNK_LEAN,
                        severity = trunkSeverity,
                        target = BodyPart.TORSO
                    )
            }
        }

        return feedback
    }

    private fun calculateAngles(
        frame: PoseFrame,
        side: SquatSide
    ): SquatAngles? {

        val points =
            sidePoints(
                frame = frame,
                side = side
            ) ?: return null

        val kneeAngle =
            AngleCalculator.calculateAngle(
                points.hip,
                points.knee,
                points.ankle,
                frame.sourceWidth,
                frame.sourceHeight
            )

        val hipAngle =
            AngleCalculator.calculateAngle(
                points.shoulder,
                points.hip,
                points.knee,
                frame.sourceWidth,
                frame.sourceHeight
            )

        if (
            !kneeAngle.isFinite() ||
            !hipAngle.isFinite()
        ) {
            return null
        }

        val trunkInclination =
            calculateInclinationFromVertical(
                start = points.shoulder,
                end = points.hip,
                frame = frame
            )

        val shankInclination =
            calculateInclinationFromVertical(
                start = points.knee,
                end = points.ankle,
                frame = frame
            )

        if (
            !trunkInclination.isFinite() ||
            !shankInclination.isFinite()
        ) {
            return null
        }

        return SquatAngles(
            kneeAngle = kneeAngle,
            hipAngle = hipAngle,
            trunkInclination =
                trunkInclination,
            shankInclination =
                shankInclination
        )
    }

    private fun sidePoints(
        frame: PoseFrame,
        side: SquatSide
    ): SquatSidePoints? {

        return when (side) {

            SquatSide.LEFT -> {
                val shoulder =
                    frame.points[
                        PoseLandmark.LEFT_SHOULDER
                    ] ?: return null

                val hip =
                    frame.points[
                        PoseLandmark.LEFT_HIP
                    ] ?: return null

                val knee =
                    frame.points[
                        PoseLandmark.LEFT_KNEE
                    ] ?: return null

                val ankle =
                    frame.points[
                        PoseLandmark.LEFT_ANKLE
                    ] ?: return null

                SquatSidePoints(
                    shoulder = shoulder,
                    hip = hip,
                    knee = knee,
                    ankle = ankle
                )
            }

            SquatSide.RIGHT -> {
                val shoulder =
                    frame.points[
                        PoseLandmark.RIGHT_SHOULDER
                    ] ?: return null

                val hip =
                    frame.points[
                        PoseLandmark.RIGHT_HIP
                    ] ?: return null

                val knee =
                    frame.points[
                        PoseLandmark.RIGHT_KNEE
                    ] ?: return null

                val ankle =
                    frame.points[
                        PoseLandmark.RIGHT_ANKLE
                    ] ?: return null

                SquatSidePoints(
                    shoulder = shoulder,
                    hip = hip,
                    knee = knee,
                    ankle = ankle
                )
            }
        }
    }

    private fun calculateInclinationFromVertical(
        start: PosePoint,
        end: PosePoint,
        frame: PoseFrame
    ): Double {

        val dx =
            (
                    (end.x - start.x) *
                            frame.sourceWidth
                    ).toDouble()

        val dy =
            (
                    (end.y - start.y) *
                            frame.sourceHeight
                    ).toDouble()

        if (
            dx == 0.0 &&
            dy == 0.0
        ) {
            return Double.NaN
        }

        return Math.toDegrees(
            atan2(
                abs(dx),
                abs(dy)
            )
        )
    }

    private fun trackingFailureResult(
        frame: PoseFrame,
        trackingStatus: PoseTrackingStatus
    ) =
        FrameAnalysisResult(
            exerciseType = exerciseType,
            timestampMs = frame.timestampMs,
            trackingStatus = trackingStatus,
            phase = null,
            repetitionCount = repetitionCount,
            holdDurationMs = null,
            feedback = emptyList()
        )

    private data class SquatSidePoints(
        val shoulder: PosePoint,
        val hip: PosePoint,
        val knee: PosePoint,
        val ankle: PosePoint
    )

    private data class SquatAngles(
        val kneeAngle: Double,
        val hipAngle: Double,
        val trunkInclination: Double,
        val shankInclination: Double
    ) {

        val trunkShankDifference: Double
            get() =
                trunkInclination -
                        shankInclination
    }
}