package com.scare.app.ui.exercise.live

import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.CameraView
import com.scare.app.ui.exercise.exerciseCameraGuideResource
import com.scare.app.ui.exercise.exerciseCameraSpeechResource
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PostureFeedback
import com.scare.app.presentation.exercise.plank.PlankSessionState
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.WorkoutEndReason
import com.scare.app.session.WorkoutPreparationReason
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.session.WorkoutSessionState
import com.scare.app.ui.components.ScareVisualTone
import java.util.Locale

/** Resource IDs and formatted values only; no independent Live state machine or session ownership. */
internal data class LiveMetric(val value: String, val label: Int, val unit: Int? = null)
internal data class LiveControl(val event: WorkoutUserEvent, val label: Int, val enabled: Boolean = true)
internal data class LiveFeedback(val message: Int, val tone: ScareVisualTone, val code: String = "", val severity: FeedbackSeverity? = null)
internal data class LiveCameraGuidance(val status: Int, val instruction: Int, val view: Int? = null, val speech: Int? = null)
internal enum class LiveScreenMode { CAMERA, STATE_PANEL }
internal data class LiveDisplay(
    val status: Int,
    val title: Int,
    val message: Int,
    val tone: ScareVisualTone,
    val controls: List<LiveControl>,
    val metrics: List<LiveMetric> = emptyList(),
    val feedback: List<LiveFeedback> = emptyList(),
    val showsCurrentAnalysis: Boolean = false,
    val mode: LiveScreenMode = LiveScreenMode.STATE_PANEL,
    val progress: WorkoutSessionProgress? = null,
    val primaryMetrics: List<LiveMetric> = emptyList(),
    val completedSetCount: Int = 0,
    val analysisFrameKey: String? = null,
    val speechCommand: CoachingCommand? = null,
    val plankTimer: String? = null,
    val cameraGuidance: LiveCameraGuidance? = null,
    val readiness: com.scare.app.session.WorkoutReadiness? = null,
    val phaseScope: String? = null,
    val acceptedRepetition: Int? = null,
    val restSeconds: Int? = null,
    val restPaused: Boolean = false,
    val restTotalSeconds: Int? = null,
    val restAutomaticStart: Boolean = false,
    val restExit: Boolean = false,
    val isPlank: Boolean = false
)

internal fun repetitionLiveDisplay(state: WorkoutSessionState?, tracking: PoseTrackingStatus?,
    feedback: List<PostureFeedback>, analysisTimestampMs: Long? = null, selectedView: CameraView? = null): LiveDisplay {
    if (state == null) return unavailableDisplay()
    val conflict = state.saveConflict != null || state.progress == WorkoutSessionProgress.CONTRACT_VIOLATION
    var display = sessionDisplay(state.progress, state.preparationReason, tracking, feedback, conflict,
        state.saveAttempt?.status, state.outcome?.reason, isPlank = false,
        restExit = state.canSaveCompletedSetsOnExit)
    val savedView = state.progress == WorkoutSessionProgress.SAVE_PENDING ||
        state.progress == WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE || conflict
    val outcome = state.outcome.takeIf { state.progress == WorkoutSessionProgress.FINISHED || conflict }
    val candidate = state.saveCandidate.takeIf { savedView && outcome == null }
    val activeDuration = state.activeExerciseMs
    val duration = activeDuration ?: outcome?.durationMs ?: candidate?.durationMs ?: state.durationMs
    val total = outcome?.totalRepetitions ?: candidate?.totalRepetitions ?: state.totalRepetitions
    val set = outcome?.currentSetNumber ?: candidate?.currentSetNumber ?: state.currentSetNumber
    val current = outcome?.currentSetRepetitions ?: candidate?.currentSetRepetitions ?: state.currentSetRepetitions
    val main = when {
        outcome != null || candidate != null -> LiveMetric(total.toString(), R.string.live_total_repetitions, R.string.exercise_repetition_unit)
        state.progress == WorkoutSessionProgress.RESTING -> LiveMetric(
            (state.completedSetRepetitions.lastOrNull() ?: 0).toString(), R.string.live_completed_repetitions, R.string.exercise_repetition_unit)
        else -> LiveMetric(current.toString(), R.string.live_current_set_repetitions, R.string.exercise_repetition_unit)
    }
    val durationLabel = when {
        activeDuration != null -> R.string.live_active_exercise_duration
        outcome != null -> R.string.live_record_duration
        candidate != null -> R.string.live_candidate_duration
        else -> R.string.live_session_duration
    }
    display = display.copy(metrics = listOf(main,
        LiveMetric(state.goal.repetitionsPerSet.toString(), R.string.live_goal_repetitions, R.string.exercise_repetition_unit),
        LiveMetric(formatSessionDuration(duration), durationLabel),
        LiveMetric("$set / ${state.goal.setCount}", R.string.live_current_set)) +
        if (main.label != R.string.live_total_repetitions) listOf(
            LiveMetric(total.toString(), R.string.live_total_repetitions, R.string.exercise_repetition_unit)) else emptyList())
    val primary = when (state.progress) {
        WorkoutSessionProgress.RESTING -> listOf(main,
            LiveMetric("${state.completedSetRepetitions.size} / ${state.goal.setCount}", R.string.live_v2_completed_sets),
            LiveMetric("${state.completedSetRepetitions.size + 1} / ${state.goal.setCount}", R.string.live_v2_next_set))
        WorkoutSessionProgress.EXIT_CONFIRMING, WorkoutSessionProgress.DISCARD_CONFIRMING -> listOf(main,
            LiveMetric("${state.completedSetRepetitions.size} / ${state.goal.setCount}", R.string.live_v2_completed_sets),
            LiveMetric(formatSessionDuration(duration), durationLabel))
        else -> display.metrics.take(3)
    }
    return display.withLiveV2(state.progress, conflict, state.completedSetRepetitions.size,
        analysisTimestampMs?.let { "${state.goal.exerciseType}/${state.startedAt}/${state.measurementSegmentId}/$it" }, primary)
        .copy(cameraGuidance = cameraGuidance(state.goal.exerciseType, state.progress, tracking,
            state.readiness?.cameraView, selectedView, state.readiness?.awaitingCameraView == true).takeUnless { conflict },
            readiness = state.readiness,
            acceptedRepetition = when (state.progress) {
                WorkoutSessionProgress.MEASURING -> current.takeIf { it > 0 }
                WorkoutSessionProgress.RESTING -> state.completedSetRepetitions.lastOrNull()
                else -> null
            },
            phaseScope = state.readiness?.let {
                "${state.goal.exerciseType}/${state.startedAt}/${state.measurementSegmentId}/${state.currentSetNumber}" })
}

internal fun plankLiveDisplay(state: PlankSessionState?, tracking: PoseTrackingStatus?,
    feedback: List<PostureFeedback>, analysisTimestampMs: Long? = null): LiveDisplay {
    if (state == null) return unavailableDisplay()
    val goal = state.config?.goal
    val display = sessionDisplay(state.progress, state.preparationReason, tracking, feedback, false, null, null,
        isPlank = true, restExit = state.canSaveCompletedSetsOnExit)
    val current = if (state.progress == WorkoutSessionProgress.RESTING)
        state.completedSetHoldDurations.lastOrNull() ?: 0 else state.currentSetHoldDurationMs
    val measured = display.copy(metrics = if (goal == null) listOf(
        LiveMetric(String.format(Locale.ROOT, "%.1f", state.acceptedHoldDurationMs / 1000.0),
            R.string.live_hold_duration, R.string.live_seconds),
        LiveMetric(formatSessionDuration(state.acceptedHoldDurationMs), R.string.live_active_exercise_duration)) else listOf(
        LiveMetric(String.format(Locale.ROOT, "%.1f", current / 1000.0),
            if (state.progress == WorkoutSessionProgress.RESTING) R.string.live_completed_set else R.string.live_hold_duration,
            R.string.live_seconds),
        LiveMetric(String.format(Locale.ROOT, "%.1f", goal.holdDurationMsPerSet / 1000.0), R.string.plank_goal_hold, R.string.live_seconds),
        LiveMetric(formatSessionDuration(state.acceptedHoldDurationMs), R.string.live_active_exercise_duration),
        LiveMetric("${state.currentSetNumber} / ${goal.setCount}", R.string.live_current_set),
        LiveMetric(String.format(Locale.ROOT, "%.1f", state.acceptedHoldDurationMs / 1000.0), R.string.plank_total_hold, R.string.live_seconds)))
    val primary = if (goal == null) measured.metrics else listOf(
        LiveMetric(formatSessionDuration(current), R.string.live_hold_duration),
        LiveMetric(formatSessionDuration(goal.holdDurationMsPerSet), R.string.live_v2_goal_time),
        LiveMetric("${state.currentSetNumber} / ${goal.setCount}", R.string.live_current_set))
    return measured.withLiveV2(state.progress, false, state.completedSetHoldDurations.size,
        analysisTimestampMs?.let { "PLANK/${state.startedAt}/${state.measurementSegmentId}/$it" }, primary,
        formatSessionDuration(state.currentSetHoldDurationMs))
        .copy(cameraGuidance = cameraGuidance(ExerciseType.PLANK, state.progress, tracking, state.readiness?.cameraView,
            awaitingCameraView = state.readiness?.awaitingCameraView == true),
            readiness = state.readiness,
            phaseScope = state.readiness?.let { "PLANK/${state.startedAt}/${state.measurementSegmentId}/${state.currentSetNumber}" })

}

private fun unavailableDisplay() = LiveDisplay(R.string.live_unavailable, R.string.live_unavailable,
    R.string.live_unavailable, ScareVisualTone.Neutral, emptyList())

private fun sessionDisplay(progress: WorkoutSessionProgress, reason: WorkoutPreparationReason?,
    tracking: PoseTrackingStatus?, feedback: List<PostureFeedback>, conflict: Boolean,
    saveStatus: WorkoutSaveStatus?, endReason: WorkoutEndReason?, isPlank: Boolean, restExit: Boolean): LiveDisplay {
    fun control(event: WorkoutUserEvent, label: Int, enabled: Boolean = true) = LiveControl(event, label, enabled)
    val end = control(WorkoutUserEvent.REQUEST_EXIT, R.string.live_end)
    fun display(status: Int, title: Int = status, message: Int, tone: ScareVisualTone = ScareVisualTone.Neutral,
        controls: List<LiveControl> = emptyList()) =
        LiveDisplay(status, title, message, tone, controls, restExit = restExit, isPlank = isPlank)
    if (conflict) return display(R.string.live_conflict, message = R.string.live_conflict_body, tone = ScareVisualTone.Error)
    return when (progress) {
        WorkoutSessionProgress.READY -> display(R.string.live_ready, message = R.string.live_ready_body,
            controls = listOf(control(WorkoutUserEvent.START, R.string.exercise_start)))
        WorkoutSessionProgress.PREPARING -> {
            val title = when (reason) {
                WorkoutPreparationReason.INITIAL -> R.string.live_preparing_initial
                WorkoutPreparationReason.NEXT_SET, WorkoutPreparationReason.AUTOMATIC_NEXT_SET -> R.string.live_preparing_next_set
                WorkoutPreparationReason.RESUME, WorkoutPreparationReason.SAVE_RETURN,
                WorkoutPreparationReason.ANALYSIS_RECOVERY -> R.string.live_preparing_again
                null -> R.string.live_preparing_initial
            }
            val body = if (reason == WorkoutPreparationReason.NEXT_SET || reason == WorkoutPreparationReason.AUTOMATIC_NEXT_SET)
                if (isPlank) R.string.plank_preparing_next_body else R.string.live_preparing_next_body
                else if (reason == WorkoutPreparationReason.INITIAL || reason == null) R.string.live_preparing_initial_body
                else R.string.live_preparing_again_body
            val trackingBody = when (tracking) {
                PoseTrackingStatus.NO_POSE -> R.string.live_no_pose
                PoseTrackingStatus.LOW_CONFIDENCE -> R.string.live_low_confidence
                null -> R.string.live_tracking_pending
                PoseTrackingStatus.TRACKING -> body
            }
            display(R.string.live_preparing, title, trackingBody, ScareVisualTone.Preparing,
                listOf(control(WorkoutUserEvent.PAUSE, R.string.live_pause), end))
        }
        WorkoutSessionProgress.MEASURING -> {
            val base = display(R.string.live_measuring, message = R.string.live_measuring_body,
                tone = ScareVisualTone.Measuring, controls = listOf(control(WorkoutUserEvent.PAUSE, R.string.live_pause), end))
            when (tracking) {
                PoseTrackingStatus.NO_POSE -> base.copy(status = R.string.live_no_pose, title = R.string.live_no_pose,
                    message = R.string.live_no_pose, tone = ScareVisualTone.Warning)
                PoseTrackingStatus.LOW_CONFIDENCE -> base.copy(status = R.string.live_tracking_check,
                    title = R.string.live_tracking_check, message = R.string.live_low_confidence, tone = ScareVisualTone.Warning)
                null -> base.copy(status = R.string.live_tracking_pending, title = R.string.live_tracking_pending,
                    message = R.string.live_tracking_pending, tone = ScareVisualTone.Neutral)
                PoseTrackingStatus.TRACKING -> {
                    val notes = feedback.sortedByDescending { it.severity == FeedbackSeverity.ERROR }.map {
                        val message = feedbackMessageResource(it.code.value)
                        val tone = if (message == R.string.live_feedback_unknown) ScareVisualTone.Neutral
                            else if (it.severity == FeedbackSeverity.ERROR) ScareVisualTone.Error else ScareVisualTone.Warning
                        LiveFeedback(message, tone, it.code.value, it.severity)
                    }
                    val severity = when {
                        feedback.any { it.severity == FeedbackSeverity.ERROR } -> ScareVisualTone.Error
                        feedback.isNotEmpty() -> ScareVisualTone.Warning
                        else -> ScareVisualTone.Measuring
                    }
                    val title = when (severity) {
                        ScareVisualTone.Error -> R.string.live_posture_error
                        ScareVisualTone.Warning -> R.string.live_posture_warning
                        else -> R.string.live_measuring
                    }
                    base.copy(status = title, title = title, tone = severity, feedback = notes, showsCurrentAnalysis = true)
                }
            }
        }
        WorkoutSessionProgress.PAUSED -> display(R.string.live_paused, R.string.live_paused_title,
            if (isPlank) R.string.live_paused_plank_body else R.string.live_paused_body,
            controls = listOf(control(WorkoutUserEvent.RESUME, R.string.live_resume), end))
        WorkoutSessionProgress.RESTING -> display(R.string.live_resting, R.string.live_resting_title,
            R.string.live_resting_body, ScareVisualTone.Preparing,
            listOf(control(WorkoutUserEvent.START_NEXT_SET, R.string.live_next_set), end))
        WorkoutSessionProgress.EXIT_CONFIRMING -> display(R.string.live_exit, R.string.live_exit_title,
            if (restExit) R.string.live_rest_exit_body else R.string.live_active_exit_body, controls = listOf(
                control(WorkoutUserEvent.CONTINUE_WORKOUT, R.string.live_continue),
                if (restExit) control(WorkoutUserEvent.CONFIRM_REST_EXIT, R.string.live_rest_exit)
                else control(WorkoutUserEvent.REQUEST_DISCARD, R.string.live_discard)))
        WorkoutSessionProgress.DISCARD_CONFIRMING -> display(R.string.live_discard_confirm, R.string.live_discard_title,
            R.string.live_discard_body, ScareVisualTone.Warning, listOf(
                control(WorkoutUserEvent.CANCEL_DISCARD, R.string.live_cancel_discard),
                control(WorkoutUserEvent.CONFIRM_DISCARD, R.string.live_confirm_discard)))
        WorkoutSessionProgress.SAVE_PENDING -> if (saveStatus == WorkoutSaveStatus.OUTCOME_UNKNOWN)
            display(R.string.live_save_unknown, message = R.string.live_save_unknown_body)
            else display(R.string.live_saving, message = R.string.live_saving_body)
        WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE -> display(R.string.live_save_failed,
            message = R.string.live_save_failed_body, tone = ScareVisualTone.Warning,
            controls = if (saveStatus == WorkoutSaveStatus.NOT_SAVED_CONFIRMED) listOf(
                control(WorkoutUserEvent.RETRY_SAVE, R.string.live_retry_save, enabled = false),
                control(WorkoutUserEvent.RETURN_TO_WORKOUT, R.string.live_return_workout)) else emptyList())
        WorkoutSessionProgress.CONTRACT_VIOLATION -> display(R.string.live_conflict,
            message = R.string.live_conflict_body, tone = ScareVisualTone.Error)
        WorkoutSessionProgress.FINISHED -> display(R.string.live_finished,
            title = when (endReason) {
                WorkoutEndReason.GOAL_COMPLETED -> R.string.live_goal_completed
                WorkoutEndReason.PARTIAL_RECORD_SAVED, WorkoutEndReason.REST_EXIT -> R.string.live_partial_saved
                WorkoutEndReason.RECORD_DISCARDED, null -> R.string.live_finished
            }, message = R.string.live_finished_body)
    }
}

internal fun feedbackMessageResource(code: String): Int = when (code) {
    "squat_heel_lift" -> R.string.live_feedback_squat_heel
    "squat_too_shallow" -> R.string.live_feedback_squat_depth
    "squat_motion_not_verified" -> R.string.live_feedback_squat_motion
    "squat_knee_inward" -> R.string.live_feedback_squat_knee
    "squat_excessive_trunk_lean" -> R.string.live_feedback_squat_lean
    "squat_asymmetry" -> R.string.live_feedback_squat_asymmetry
    "LUNGE_INSUFFICIENT_DEPTH" -> R.string.live_feedback_lunge_depth
    "LUNGE_EXCESSIVE_FORWARD_LEAN" -> R.string.live_feedback_lunge_lean
    "LUNGE_MOTION_NOT_VERIFIED" -> R.string.live_feedback_lunge_motion
    "PUSHUP_INSUFFICIENT_DEPTH" -> R.string.live_feedback_pushup_depth
    "PUSHUP_BODY_MISALIGNMENT" -> R.string.live_feedback_pushup_alignment
    "PUSHUP_MOTION_NOT_VERIFIED" -> R.string.live_feedback_pushup_motion
    "PLANK_ELBOW_ANGLE" -> R.string.live_feedback_plank_elbow
    "PLANK_ELBOW_ALIGNMENT" -> R.string.live_feedback_plank_alignment
    "PLANK_BODY_MISALIGNMENT" -> R.string.live_feedback_plank_body
    "PLANK_KNEE_BENT" -> R.string.live_feedback_plank_knee
    "PLANK_POSITION_NOT_HORIZONTAL" -> R.string.live_feedback_plank_horizontal
    else -> R.string.live_feedback_unknown
}

internal fun formatSessionDuration(durationMs: Long): String {
    val seconds = durationMs / 1000
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}

/** Same ordered feedback drives the headline and speech; unknown first feedback stays silent. */
private fun LiveDisplay.withLiveV2(progress: WorkoutSessionProgress, conflict: Boolean, completedSets: Int,
    frame: String?, primary: List<LiveMetric>, timer: String? = null): LiveDisplay {
    val first = feedback.firstOrNull()
    val speech = first?.takeIf { it.message != R.string.live_feedback_unknown }?.let {
        CoachingCommand(it.code, checkNotNull(it.severity).name, it.message)
    }
    return copy(progress = progress, mode = if (!conflict && progress in listOf(
        WorkoutSessionProgress.MEASURING, WorkoutSessionProgress.PREPARING)) LiveScreenMode.CAMERA else LiveScreenMode.STATE_PANEL,
        primaryMetrics = primary, completedSetCount = completedSets, analysisFrameKey = frame,
        speechCommand = speech.takeIf { showsCurrentAnalysis }, plankTimer = timer)
}


/** Uses existing tracking/progress; not a second tracking evaluator or readiness decision. */
private fun cameraGuidance(type: ExerciseType,
    progress: WorkoutSessionProgress, tracking: PoseTrackingStatus?, view: CameraView?,
    selectedView: CameraView? = null, awaitingCameraView: Boolean = false): LiveCameraGuidance? {
    if (progress !in setOf(WorkoutSessionProgress.READY, WorkoutSessionProgress.PREPARING,
            WorkoutSessionProgress.MEASURING)) return null
    val target = selectedView ?: view
    val directionSpeech = when (target) {
        CameraView.FRONT -> R.string.camera_guide_return_front
        CameraView.SIDE -> exerciseCameraSpeechResource(type)
        else -> R.string.camera_speech_squat.takeIf { view != null }
    }
    val status = when {
        awaitingCameraView && directionSpeech != null -> directionSpeech
        progress == WorkoutSessionProgress.READY -> R.string.camera_guide_before_start
        tracking == null -> R.string.camera_guide_pending
        tracking == PoseTrackingStatus.NO_POSE -> R.string.camera_guide_no_pose
        tracking == PoseTrackingStatus.LOW_CONFIDENCE -> R.string.camera_guide_low_confidence
        // PREPARING never claims readiness or reuses a retained TRACKING value as completion.
        progress == WorkoutSessionProgress.PREPARING -> R.string.camera_guide_preparing
        else -> R.string.camera_guide_tracking
    }
    val viewLabel = when (view) {
        CameraView.FRONT -> if (selectedView == CameraView.FRONT) R.string.camera_view_front_selected else R.string.camera_view_front
        CameraView.SIDE -> if (selectedView == CameraView.SIDE) R.string.camera_view_side_selected else R.string.camera_view_side
        CameraView.OBLIQUE -> R.string.camera_view_oblique
        CameraView.UNCONFIRMED -> R.string.camera_view_unconfirmed
        else -> null
    }
    val needsCameraPrompt = awaitingCameraView || view == CameraView.UNCONFIRMED || tracking == PoseTrackingStatus.NO_POSE
    val speech = directionSpeech.takeIf { needsCameraPrompt }
    return LiveCameraGuidance(status, exerciseCameraGuideResource(type), viewLabel,
        speech)
}
