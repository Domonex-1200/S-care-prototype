package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.AngleCalculator
import com.scare.app.analysis.common.ExerciseAnalyzer
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.analysis.common.PoseQualityEvaluator
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.lunge.LungePoseRequirements
import com.scare.app.analysis.lunge.LungeThresholds
import com.scare.app.analysis.pushup.PushUpAnalyzer
import com.scare.app.analysis.pushup.PushUpPhase
import com.scare.app.analysis.pushup.PushUpPoseRequirements
import com.scare.app.analysis.pushup.PushUpSide
import com.scare.app.analysis.pushup.PushUpThresholds
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.analysis.squat.SquatPhase
import com.scare.app.analysis.squat.SquatPoseRequirements
import com.scare.app.analysis.squat.SquatSide
import com.scare.app.analysis.squat.SquatThresholds
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark

/** Owns the analyzer and readiness predicate configured from the SAME threshold objects. */
class RepetitionAnalyzerBinding private constructor(
    internal val analyzer: ExerciseAnalyzer,
    private val actualTop: (PoseFrame) -> Boolean,
    private val topPhase: (FrameAnalysisResult) -> Boolean
) {
    internal fun analyze(frame: PoseFrame, measure: (PoseAngleSample) -> Unit): FrameAnalysisResult =
        when (val source = analyzer) {
            is SquatAnalyzer -> source.analyze(frame, measure)
            is LungeAnalyzer -> source.analyze(frame, measure)
            is PushUpAnalyzer -> source.analyze(frame, measure)
            else -> source.analyze(frame)
        }

    internal fun confirmsTop(frame: PoseFrame, result: FrameAnalysisResult): Boolean =
        result.timestampMs == frame.timestampMs &&
            result.trackingStatus == PoseTrackingStatus.TRACKING && topPhase(result) && actualTop(frame)

    companion object {
        fun squat(
            quality: PoseQualityThresholds,
            thresholds: SquatThresholds = SquatThresholds.INITIAL
        ): RepetitionAnalyzerBinding = RepetitionAnalyzerBinding(
            SquatAnalyzer(quality, thresholds),
            { frame ->
                SquatSide.entries.any { side ->
                    tracks(frame, SquatPoseRequirements.forSide(side), quality) &&
                        knee(frame, side == SquatSide.LEFT) >= thresholds.kneeTopMinDeg
                }
            },
            { it.phase == SquatPhase.TOP }
        )

        fun lunge(
            quality: PoseQualityThresholds,
            thresholds: LungeThresholds = LungeThresholds.INITIAL
        ): RepetitionAnalyzerBinding = RepetitionAnalyzerBinding(
            LungeAnalyzer(quality, thresholds),
            { frame ->
                tracks(frame, LungePoseRequirements.requiredLandmarks, quality) &&
                    knee(frame, true) >= thresholds.kneeTopMinDeg - ANALYZER_ANGLE_EPSILON_DEG &&
                    knee(frame, false) >= thresholds.kneeTopMinDeg - ANALYZER_ANGLE_EPSILON_DEG
            },
            { it.phase == LungePhase.TOP }
        )

        fun pushUp(
            quality: PoseQualityThresholds,
            thresholds: PushUpThresholds = PushUpThresholds.INITIAL
        ): RepetitionAnalyzerBinding = RepetitionAnalyzerBinding(
            PushUpAnalyzer(quality, thresholds),
            { frame ->
                PushUpSide.entries.any { side ->
                    val left = side == PushUpSide.LEFT
                    tracks(frame, PushUpPoseRequirements.forSide(side), quality) &&
                        angle(frame,
                            if (left) PoseLandmark.LEFT_SHOULDER else PoseLandmark.RIGHT_SHOULDER,
                            if (left) PoseLandmark.LEFT_ELBOW else PoseLandmark.RIGHT_ELBOW,
                            if (left) PoseLandmark.LEFT_WRIST else PoseLandmark.RIGHT_WRIST
                        ) >= thresholds.elbowTopMinDeg - ANALYZER_ANGLE_EPSILON_DEG
                }
            },
            { it.phase == PushUpPhase.TOP }
        )

        private fun tracks(frame: PoseFrame, required: Set<PoseLandmark>, quality: PoseQualityThresholds) =
            frame.sourceWidth > 0 && frame.sourceHeight > 0 &&
                PoseQualityEvaluator.evaluate(frame, required, quality) == PoseTrackingStatus.TRACKING

        private fun knee(frame: PoseFrame, left: Boolean): Double = angle(
            frame,
            if (left) PoseLandmark.LEFT_HIP else PoseLandmark.RIGHT_HIP,
            if (left) PoseLandmark.LEFT_KNEE else PoseLandmark.RIGHT_KNEE,
            if (left) PoseLandmark.LEFT_ANKLE else PoseLandmark.RIGHT_ANKLE
        )

        private fun angle(frame: PoseFrame, a: PoseLandmark, b: PoseLandmark, c: PoseLandmark): Double {
            if (frame.sourceWidth <= 0 || frame.sourceHeight <= 0) return Double.NaN
            val first = frame.points[a] ?: return Double.NaN
            val vertex = frame.points[b] ?: return Double.NaN
            val third = frame.points[c] ?: return Double.NaN
            return AngleCalculator.calculateAngle(first, vertex, third, frame.sourceWidth, frame.sourceHeight)
        }

        // Matches the existing lunge/push-up numerical boundary tolerance, not a new threshold.
        // Boundary regression tests must accompany any future analyzer tolerance change.
        private const val ANALYZER_ANGLE_EPSILON_DEG = 1e-4
    }
}
