package com.scare.app.ui.exercise

import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType

/** Framing advice only; mirrors required body parts without changing analysis or camera geometry. */
internal fun exerciseCameraGuideResource(type: ExerciseType): Int = when (type) {
    ExerciseType.SQUAT -> R.string.camera_guide_squat
    ExerciseType.LUNGE -> R.string.camera_guide_lunge
    ExerciseType.PUSH_UP -> R.string.camera_guide_pushup
    ExerciseType.PLANK -> R.string.camera_guide_plank
}

internal fun exerciseCameraViewsResource(type: ExerciseType): Int = when (type) {
    ExerciseType.SQUAT -> R.string.camera_views_squat
    ExerciseType.LUNGE -> R.string.camera_views_lunge
    ExerciseType.PUSH_UP, ExerciseType.PLANK -> R.string.camera_views_floor_exercise
}

internal fun exerciseCameraSpeechResource(type: ExerciseType): Int = when (type) {
    ExerciseType.SQUAT -> R.string.camera_speech_squat_side
    ExerciseType.LUNGE -> R.string.camera_speech_lunge
    ExerciseType.PUSH_UP -> R.string.camera_speech_pushup_side
    ExerciseType.PLANK -> R.string.camera_speech_plank_side
}
