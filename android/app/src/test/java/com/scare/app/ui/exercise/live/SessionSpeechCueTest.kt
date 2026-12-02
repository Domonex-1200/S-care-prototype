package com.scare.app.ui.exercise.live

import com.scare.app.session.*
import com.scare.app.ui.components.ScareVisualTone
import org.junit.Assert.*
import org.junit.Test

class SessionSpeechCueTest {
    private fun display(progress: WorkoutSessionProgress, readiness: WorkoutReadiness? = null, scope: String = "squat/session/1") =
        LiveDisplay(0, 0, 0, ScareVisualTone.Neutral, emptyList(), progress = progress,
            readiness = readiness, phaseScope = scope)
    @Test fun `plank measuring uses a short start cue with the same key throughout the hold`() {
        val measuring = display(WorkoutSessionProgress.MEASURING, scope = "PLANK/session/1").copy(isPlank = true)
        val cue = sessionSpeechCue(measuring, true)
        assertEquals("유지 시작", cue?.text)
        assertEquals(cue, sessionSpeechCue(measuring.copy(plankTimer = "00:08"), true))
        assertTrue(measuring.silencesPostureSpeech())
        assertFalse(measuring.copy(progress = WorkoutSessionProgress.PREPARING).silencesPostureSpeech())
        assertFalse(measuring.copy(isPlank = false).silencesPostureSpeech())
    }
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
        assertTrue(sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, lost), true)!!.text.contains("다시"))
        val ready = WorkoutReadiness(CameraReadiness.READY, 5)
        assertNotEquals(sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, ready, "old"), true)?.key,
            sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, ready, "new"), true)?.key)
    }
    @Test fun `prepared countdown reads each second and rest counts down the final five seconds`() {
        for (duration in listOf(3, 5, 10)) {
            val seconds = (duration downTo 1).toList()
            val cues = seconds.map {
                sessionSpeechCue(display(WorkoutSessionProgress.PREPARING, WorkoutReadiness(CameraReadiness.READY, it)), true)!!
            }
            assertEquals(seconds.map(Int::toString), cues.map { it.text })
            assertEquals(duration, cues.map { it.key }.distinct().size)
        }
        for (duration in listOf(1, 30, 180)) {
            val rest = display(WorkoutSessionProgress.RESTING).copy(restTotalSeconds = duration)
            val countdownStart = minOf(duration, 5)
            val cues = (countdownStart downTo 1).map {
                sessionSpeechCue(rest.copy(restSeconds = it, restAutomaticStart = true), true)!!
            }
            assertEquals("${countdownStart}초 뒤 자동 시작.", cues.first().text)
            assertEquals((countdownStart - 1 downTo 1).map(Int::toString), cues.drop(1).map { it.text })
            assertEquals(countdownStart, cues.map { it.key }.distinct().size)
            assertTrue(sessionSpeechCue(rest.copy(restSeconds = 0), true)!!.text.contains("휴식이 끝났습니다"))
            assertNull(sessionSpeechCue(rest.copy(restSeconds = 0, restAutomaticStart = true), true))
        }
        val firstRestTick = display(WorkoutSessionProgress.RESTING)
            .copy(restSeconds = 30, restTotalSeconds = 30, acceptedRepetition = 10)
        assertEquals("10 회. 30초간 휴식합니다.", sessionSpeechCue(firstRestTick, true)?.text)
    }
    @Test fun `unowned fixtures do not create automatic speech`() {
        assertNull(sessionSpeechCue(display(WorkoutSessionProgress.PREPARING).copy(phaseScope = null), true))
    }

    @Test fun `camera direction is deduped per preparation segment and yields to the countdown`() {
        val preparing = display(WorkoutSessionProgress.PREPARING, WorkoutReadiness(CameraReadiness.ADJUST))
        val guide = "옆에서 어깨부터 발목까지 보이게 해 주세요."
        assertEquals(guide, sessionSpeechCue(preparing, true, guide)?.text)
        assertEquals(sessionSpeechCue(preparing, true, guide)?.key,
            sessionSpeechCue(preparing.copy(readiness = WorkoutReadiness(CameraReadiness.MISSING)), true, guide)?.key)
        val ready = preparing.copy(readiness = WorkoutReadiness(CameraReadiness.READY, 3))
        assertEquals("3", sessionSpeechCue(ready, true, guide)?.text)
        assertNotEquals(sessionSpeechCue(preparing, true, guide)?.key,
            sessionSpeechCue(preparing.copy(phaseScope = "recovery"), true, guide)?.key)
    }

    @Test fun `different posture hints wait seven seconds and the same hint waits eighteen`() {
        val gate = SpeechRepeatGate(7_000, 18_000)
        assertTrue(gate.allows("lean", 0))
        gate.record("lean", 0)
        assertFalse(gate.allows("depth", 6_999))
        assertTrue(gate.allows("depth", 7_000))
        gate.record("depth", 7_000)
        assertFalse(gate.allows("lean", 17_999))
        assertTrue(gate.allows("lean", 18_000))
    }
}
