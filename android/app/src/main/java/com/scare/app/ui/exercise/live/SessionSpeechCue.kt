package com.scare.app.ui.exercise.live

import com.scare.app.session.CameraReadiness
import com.scare.app.session.WorkoutSessionProgress

internal data class SessionSpeechCue(val key: String, val text: String)

/** Lifecycle cues describe the accepted session state; they never classify exercise form. */
internal fun sessionSpeechCue(display: LiveDisplay, countEnabled: Boolean): SessionSpeechCue? {
    val scope = display.phaseScope ?: return null
    val cue = when (display.progress) {
        WorkoutSessionProgress.PREPARING -> {
            val readiness = display.readiness
            if (readiness?.level == CameraReadiness.READY && readiness.remainingSeconds != null && readiness.remainingSeconds > 0) {
                if (countEnabled) "COUNT/${readiness.remainingSeconds}" to readiness.remainingSeconds.toString()
                else "READY" to "준비됐습니다. 잠시 후 운동을 시작합니다."
            } else if (readiness?.recovering == true) "RECOVER" to "카메라 인식이 불안정해 측정을 잠시 멈춥니다. 자세를 다시 맞춰 주세요."
            else "PREPARE" to "운동을 준비합니다. 몸이 보이도록 카메라 위치와 시작 자세를 맞춰 주세요."
        }
        WorkoutSessionProgress.MEASURING -> "START" to "운동을 시작합니다."
        WorkoutSessionProgress.PAUSED -> "PAUSE" to "운동을 일시정지했습니다."
        WorkoutSessionProgress.RESTING -> "REST" to "세트를 마쳤습니다. 휴식 후 다음 세트를 시작해 주세요."
        WorkoutSessionProgress.FINISHED -> "FINISH" to "운동을 마쳤습니다. 수고하셨습니다."
        else -> return null
    }
    return SessionSpeechCue("$scope/${cue.first}", cue.second)
}
