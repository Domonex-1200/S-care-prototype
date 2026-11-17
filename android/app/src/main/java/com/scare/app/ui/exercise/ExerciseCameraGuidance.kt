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
