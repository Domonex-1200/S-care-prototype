package com.scare.app.ui.exercise.live

import com.scare.app.session.CameraReadiness
import com.scare.app.session.WorkoutSessionProgress

internal data class SessionSpeechCue(val key: String, val text: String, val countdown: Boolean = false)

internal fun LiveDisplay.silencesPostureSpeech() = isPlank && progress == WorkoutSessionProgress.MEASURING

/** Lifecycle cues describe the accepted session state; they never classify exercise form. */
internal fun sessionSpeechCue(display: LiveDisplay, countEnabled: Boolean, cameraDirection: String? = null): SessionSpeechCue? {
    val scope = display.phaseScope ?: return null
    val cue = when (display.progress) {
        WorkoutSessionProgress.PREPARING -> {
            val readiness = display.readiness
            if (readiness?.level == CameraReadiness.READY && readiness.remainingSeconds != null && readiness.remainingSeconds > 0) {
                if (countEnabled) "COUNT/${readiness.remainingSeconds}" to readiness.remainingSeconds.toString()
                else "READY" to "준비됐습니다. 잠시 후 운동을 시작합니다."
            } else if (cameraDirection != null) "CAMERA" to cameraDirection
            else if (readiness?.recovering == true) "RECOVER" to "자세를 다시 맞춰 주세요."
            else "PREPARE" to "시작 자세를 맞춰 주세요."
        }
        WorkoutSessionProgress.MEASURING -> "START" to if (display.isPlank) "유지 시작" else "운동을 시작합니다."
        WorkoutSessionProgress.PAUSED -> "PAUSE" to "운동을 일시정지했습니다."
        WorkoutSessionProgress.RESTING -> {
            val seconds = display.restSeconds
            val repetitions = display.acceptedRepetition?.let { "$it 회. " }.orEmpty()
            when {
                display.restPaused -> "REST_PAUSE" to "휴식 타이머를 멈췄습니다."
                seconds == 0 && display.restAutomaticStart -> return null
                seconds == 0 -> "REST_END" to "휴식이 끝났습니다. 다음 세트를 시작해 주세요."
                seconds != null && seconds in 1..5 && countEnabled ->
                    "REST_COUNT/$seconds" to if (display.restAutomaticStart &&
                        seconds == minOf(5, display.restTotalSeconds ?: 5))
                        "${seconds}초 뒤 자동 시작." else "$seconds"
                display.restTotalSeconds != null -> "REST" to "${repetitions}${display.restTotalSeconds}초간 휴식합니다."
                else -> "REST" to "${repetitions}세트를 마쳤습니다. 휴식 후 다음 세트를 시작해 주세요."
            }
        }
        WorkoutSessionProgress.FINISHED -> "FINISH" to
            "${display.acceptedRepetition?.let { "$it 회. " }.orEmpty()}운동을 마쳤습니다. 수고하셨습니다."
        else -> return null
    }
    return SessionSpeechCue("$scope/${cue.first}", cue.second,
        cue.first.startsWith("COUNT/") || cue.first.startsWith("REST_COUNT/"))
}
