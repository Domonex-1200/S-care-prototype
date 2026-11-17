package com.scare.app.ui.exercise.live

import com.scare.app.session.*
import com.scare.app.ui.components.ScareVisualTone
import org.junit.Assert.*
import org.junit.Test

class SessionSpeechCueTest {
    private fun display(progress: WorkoutSessionProgress, readiness: WorkoutReadiness? = null, scope: String = "squat/session/1") =
        LiveDisplay(0, 0, 0, ScareVisualTone.Neutral, emptyList(), progress = progress,
            readiness = readiness, phaseScope = scope)
    @Test fun `preparation countdown start pause rest and finish have distinct cues`() {
        val cues = listOf(WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.MEASURING,
            WorkoutSessionProgress.PAUSED, WorkoutSessionProgress.RESTING, WorkoutSessionProgress.FINISHED)
            .map { sessionSpeechCue(display(it), true)!! }
        assertEquals(5, cues.map { it.key }.toSet().size)
        assertTrue(cues.all { it.text.isNotBlank() })
    }
    @Test fun `countdown speaks a number only when ready and enabled`() {
        val ready = WorkoutReadiness(CameraReadiness.READY, 5)
        val cue = sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, ready), true)!!
        assertEquals("5", cue.text)
        val quiet = sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, ready), false)!!
        assertFalse(quiet.text == "5")
        assertEquals(quiet.key, sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, ready.copy(remainingSeconds = 4)), false)?.key)
    }
    @Test fun `tracking recovery announces interruption and fresh segment permits new countdown`() {
        val lost = WorkoutReadiness(CameraReadiness.MISSING, recovering = true)
        assertTrue(sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, lost), true)!!.text.contains("잠시"))
        val ready = WorkoutReadiness(CameraReadiness.READY, 5)
        assertNotEquals(sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, ready, "old"), true)?.key,
            sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, ready, "new"), true)?.key)
    }
    @Test fun `unowned fixtures do not create automatic speech`() {
        assertNull(sessionSpeechCue(display(WorkoutSessionProgress.PREPARING).copy(phaseScope = null), true))
    }
}
