package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.AngleCalculator
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.ExerciseAnalyzer
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.analysis.common.PoseQualityEvaluator
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.PostureFeedback
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.RepetitionPhaseComparison
import com.scare.app.analysis.common.RepetitionRejection
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.lunge.LungeThresholds
import com.scare.app.analysis.lunge.LungeFeedbackCode
import com.scare.app.analysis.pushup.PushUpAnalyzer
import com.scare.app.analysis.pushup.PushUpPhase
import com.scare.app.analysis.pushup.PushUpPoseRequirements
import com.scare.app.analysis.pushup.PushUpSide
import com.scare.app.analysis.pushup.PushUpThresholds
import com.scare.app.analysis.pushup.PushUpFeedbackCode
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.analysis.squat.FrontSquatAnalyzer
import com.scare.app.analysis.squat.SquatPhase
import com.scare.app.analysis.squat.SquatPoseRequirements
import com.scare.app.analysis.squat.SquatSide
import com.scare.app.analysis.squat.SquatThresholds
import com.scare.app.analysis.squat.SquatFeedbackCode
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark

/** Owns the analyzer and readiness predicate configured from the SAME threshold objects. */
class RepetitionAnalyzerBinding private constructor(
    internal val analyzer: ExerciseAnalyzer,
    private val actualTop: (PoseFrame) -> Boolean,
    private val topPhase: (FrameAnalysisResult) -> Boolean,
    private val comparison: RepetitionPhaseComparison?,
    private val frontSquat: FrontSquatAnalyzer? = null
) {
    internal fun analyze(frame: PoseFrame, measure: (PoseAngleSample) -> Unit): FrameAnalysisResult {
        return analyzeAt(frame, null, measure = measure)
    }

    internal fun continuesFrontalMotion(frame: PoseFrame, requireStableSupport: Boolean): Boolean =
        frontSquat?.continuesFrontalMotion(frame, requireStableSupport) == true

    internal fun waitsForFrontalSupport(frame: PoseFrame): Boolean = frontSquat?.waitingForFootSupport(frame) == true

    internal fun analyzeAt(frame: PoseFrame, view: CameraView?, assessmentView: CameraView? = view,
        requireStandingReturn: Boolean = false,
        measure: (PoseAngleSample) -> Unit): FrameAnalysisResult {
        if (view == CameraView.FRONT) {
            return frontSquat?.analyze(frame, assessKnees = assessmentView == CameraView.FRONT,
                requireStandingReturn = requireStandingReturn) {
                measure(it.atView(assessmentView ?: view))
            }
                ?: FrameAnalysisResult(analyzer.exerciseType, frame.timestampMs,
                PoseTrackingStatus.LOW_CONFIDENCE, null, 0, null, emptyList())
        }
        var sample: PoseAngleSample? = null
        val capture: (PoseAngleSample) -> Unit = { angles ->
            sample = angles
            measure(if (assessmentView == null) angles else angles.atView(assessmentView))
        }
        val result = when (val source = analyzer) {
            is SquatAnalyzer -> source.analyze(frame, capture, assessHeel = assessmentView == CameraView.SIDE)
            is LungeAnalyzer -> source.analyze(frame, capture)
            is PushUpAnalyzer -> source.analyze(frame, capture)
            else -> source.analyze(frame)
        }
        if (assessmentView == CameraView.OBLIQUE || assessmentView == CameraView.UNCONFIRMED) {
            comparison?.clear()
            return result.copy(feedback = result.feedback.filter { it.code != SquatFeedbackCode.EXCESSIVE_TRUNK_LEAN &&
                it.code != LungeFeedbackCode.EXCESSIVE_FORWARD_LEAN })
        }
        val bottom = result.phase == SquatPhase.BOTTOM || result.phase == LungePhase.BOTTOM || result.phase == PushUpPhase.BOTTOM
        val correction = comparison?.observe(sample, topPhase(result), bottom)
        return if (correction == null || result.feedback.any { it.code == correction.code }) result
        else result.copy(feedback = result.feedback + correction)
    }

    internal fun resetSegment() {
        comparison?.clear()
        analyzer.reset()
        frontSquat?.reset()
    }

    internal fun rejection(view: CameraView?): RepetitionRejection? =
        if (view == CameraView.FRONT) frontSquat?.repetitionRejection else when (val source = analyzer) {
            is SquatAnalyzer -> source.repetitionRejection
            is LungeAnalyzer -> source.repetitionRejection
            is PushUpAnalyzer -> source.repetitionRejection
            else -> null
        }

    internal fun inMotion(result: FrameAnalysisResult): Boolean =
        result.trackingStatus == PoseTrackingStatus.TRACKING && result.phase != null && !topPhase(result)

    internal fun confirmsTop(frame: PoseFrame, result: FrameAnalysisResult, view: CameraView? = null): Boolean =
        result.timestampMs == frame.timestampMs &&
            result.trackingStatus == PoseTrackingStatus.TRACKING && topPhase(result) &&
            (view == CameraView.FRONT && frontSquat != null || actualTop(frame))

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
            { it.phase == SquatPhase.TOP },
            RepetitionPhaseComparison(thresholds.kneeTopMinDeg, thresholds.kneeBottomMaxDeg,
                PostureFeedback(SquatFeedbackCode.EXCESSIVE_TRUNK_LEAN, FeedbackSeverity.WARNING, BodyPart.TORSO)) { sample, point ->
                val trunk = sample.angles[PoseAngle.TRUNK_INCLINATION]
                val shin = sample.angles[PoseAngle.SHANK_INCLINATION]
                val bend = minOf(point, 6 - point)
                val allowance = thresholds.trunkShankWarningMaxDiffDeg - 2.0 * (3 - bend)
                if (trunk == null || shin == null) null else kotlin.math.abs(trunk - shin) <= allowance
            }.takeIf { thresholds.motion == null },
            FrontSquatAnalyzer(quality, thresholds.kneeTopMinDeg)
        )

        fun lunge(
            quality: PoseQualityThresholds,
            thresholds: LungeThresholds = LungeThresholds.INITIAL
        ): RepetitionAnalyzerBinding {
            val analyzer = LungeAnalyzer(quality, thresholds)
            return RepetitionAnalyzerBinding(
                analyzer,
                analyzer::isReadyPose,
                { it.phase == LungePhase.TOP },
                RepetitionPhaseComparison(thresholds.kneeTopMinDeg, thresholds.frontKneeBottomMaxDeg,
                    PostureFeedback(LungeFeedbackCode.EXCESSIVE_FORWARD_LEAN, FeedbackSeverity.WARNING, BodyPart.TORSO)) { sample, point ->
                    val bend = minOf(point, 6 - point)
                    sample.angles[PoseAngle.TRUNK_INCLINATION]?.let {
                        it <= thresholds.trunkWarningMaxInclinationDeg - (3 - bend) * 2
                    }
                }.takeIf { thresholds.motion == null }
            )
        }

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
            { it.phase == PushUpPhase.TOP },
            RepetitionPhaseComparison(thresholds.elbowTopMinDeg, thresholds.elbowBottomMaxDeg,
                PostureFeedback(PushUpFeedbackCode.BODY_MISALIGNMENT, FeedbackSeverity.WARNING, BodyPart.HIP)) { sample, _ ->
                sample.angles[PoseAngle.BODY_ALIGNMENT]?.let { it >= thresholds.bodyGoodMinDeg }
            }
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
