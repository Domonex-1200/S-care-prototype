package com.scare.app.ui.exercise.live

import com.scare.app.R
import com.scare.app.analysis.common.*
import com.scare.app.presentation.exercise.plank.PlankSessionState
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.*
import com.scare.app.ui.components.ScareVisualTone
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class LiveExerciseDisplayTest {
    private val clock = object : SessionClock {
        override fun utcNow() = Instant.EPOCH
        override fun monotonicNowMs() = 0L
    }
    private fun state(type: ExerciseType = ExerciseType.SQUAT) =
        WorkoutSessionController(RepetitionWorkoutGoal(type, 10, 3), clock).state
    private fun feedback(code: String, severity: FeedbackSeverity = FeedbackSeverity.ERROR) =
        PostureFeedback(object : FeedbackCode { override val value = code }, severity, null)
    private fun display(progress: WorkoutSessionProgress) = repetitionLiveDisplay(state().copy(progress = progress),
        PoseTrackingStatus.TRACKING, listOf(feedback("squat_too_shallow")))

    @Test fun `progress alone selects controls and non measuring states mask old feedback`() {
        val expected = mapOf(
            WorkoutSessionProgress.READY to listOf(WorkoutUserEvent.START),
            WorkoutSessionProgress.PREPARING to listOf(WorkoutUserEvent.PAUSE, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.MEASURING to listOf(WorkoutUserEvent.PAUSE, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.PAUSED to listOf(WorkoutUserEvent.RESUME, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.RESTING to listOf(WorkoutUserEvent.START_NEXT_SET, WorkoutUserEvent.REQUEST_EXIT),
            WorkoutSessionProgress.EXIT_CONFIRMING to listOf(WorkoutUserEvent.CONTINUE_WORKOUT, WorkoutUserEvent.REQUEST_DISCARD),
            WorkoutSessionProgress.DISCARD_CONFIRMING to listOf(WorkoutUserEvent.CANCEL_DISCARD, WorkoutUserEvent.CONFIRM_DISCARD),
            WorkoutSessionProgress.SAVE_PENDING to emptyList(),
            WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE to emptyList(),
            WorkoutSessionProgress.CONTRACT_VIOLATION to emptyList(),
            WorkoutSessionProgress.FINISHED to emptyList())
        val statuses = mapOf(
            WorkoutSessionProgress.READY to R.string.live_ready,
            WorkoutSessionProgress.PREPARING to R.string.live_preparing,
            WorkoutSessionProgress.MEASURING to R.string.live_posture_error,
            WorkoutSessionProgress.PAUSED to R.string.live_paused,
            WorkoutSessionProgress.RESTING to R.string.live_resting,
            WorkoutSessionProgress.EXIT_CONFIRMING to R.string.live_exit,
            WorkoutSessionProgress.DISCARD_CONFIRMING to R.string.live_discard_confirm,
            WorkoutSessionProgress.SAVE_PENDING to R.string.live_saving,
            WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE to R.string.live_save_failed,
            WorkoutSessionProgress.CONTRACT_VIOLATION to R.string.live_conflict,
            WorkoutSessionProgress.FINISHED to R.string.live_finished)
        expected.forEach { (progress, events) ->
            val result = display(progress)
            assertEquals(statuses.getValue(progress), result.status)
            assertEquals(events, result.controls.filter { it.enabled }.map { it.event })
            if (progress != WorkoutSessionProgress.MEASURING) {
                assertTrue(result.feedback.isEmpty()); assertFalse(result.showsCurrentAnalysis)
            }
        }
    }

    @Test fun `preparation reasons are copied from session not inferred from count or tracking`() {
        WorkoutPreparationReason.entries.forEach { reason ->
            val result = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.PREPARING,
                preparationReason = reason, currentSetRepetitions = 7), PoseTrackingStatus.TRACKING,
                listOf(feedback("squat_too_shallow")))
            assertEquals(when (reason) {
                WorkoutPreparationReason.INITIAL -> R.string.live_preparing_initial
                WorkoutPreparationReason.NEXT_SET, WorkoutPreparationReason.AUTOMATIC_NEXT_SET -> R.string.live_preparing_next_set
                else -> R.string.live_preparing_again
            }, result.title)
            assertTrue(result.feedback.isEmpty())
        }
    }

    @Test fun `tracking loss and pending tracking mask old feedback`() {
        listOf(PoseTrackingStatus.NO_POSE, PoseTrackingStatus.LOW_CONFIDENCE, null).forEach {
            val result = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING), it,
                listOf(feedback("squat_too_shallow")))
            assertTrue(result.feedback.isEmpty())
            assertFalse(result.showsCurrentAnalysis)
            assertNotEquals(R.string.live_posture_error, result.status)
        }
    }

    @Test fun `tracking with no feedback stays neutral measuring never confirms good posture`() {
        val result = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, emptyList())
        assertEquals(R.string.live_measuring, result.status)
        assertTrue(result.feedback.isEmpty())
        assertTrue(result.showsCurrentAnalysis)
    }

    @Test fun `errors precede warnings while all feedback survives`() {
        val result = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, listOf(feedback("squat_knee_inward", FeedbackSeverity.WARNING),
                feedback("squat_too_shallow")))
        assertEquals(ScareVisualTone.Error, result.tone)
        assertEquals(listOf(R.string.live_feedback_squat_depth, R.string.live_feedback_squat_knee), result.feedback.map { it.message })
    }

    @Test fun `warning only remains warning`() {
        val result = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, listOf(feedback("PLANK_KNEE_BENT", FeedbackSeverity.WARNING)))
        assertEquals(ScareVisualTone.Warning, result.tone)
    }

    @Test fun `feedback mapping keeps exact case and unknown codes are neutral`() {
        val codes = listOf("squat_too_shallow", "squat_knee_inward", "squat_excessive_trunk_lean", "squat_asymmetry",
            "LUNGE_INSUFFICIENT_DEPTH", "LUNGE_EXCESSIVE_FORWARD_LEAN", "PUSHUP_INSUFFICIENT_DEPTH",
            "PUSHUP_BODY_MISALIGNMENT", "PLANK_ELBOW_ANGLE", "PLANK_ELBOW_ALIGNMENT", "PLANK_BODY_MISALIGNMENT", "PLANK_KNEE_BENT")
        codes.forEach { assertNotEquals(R.string.live_feedback_unknown, feedbackMessageResource(it)) }
        assertEquals(R.string.live_feedback_unknown, feedbackMessageResource("SQUAT_TOO_SHALLOW"))
        val result = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, listOf(feedback("unknown")))
        assertEquals(ScareVisualTone.Neutral, result.feedback.single().tone)
        assertEquals(ScareVisualTone.Error, result.tone) // Preserve the analyzer severity even for unknown copy.
    }

    @Test fun `repetition displays recognized session values for all three exercises`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val result = repetitionLiveDisplay(state(type).copy(progress = WorkoutSessionProgress.MEASURING,
                currentSetNumber = 2, currentSetRepetitions = 4, completedSetRepetitions = listOf(10), durationMs = 125000),
                PoseTrackingStatus.TRACKING, emptyList())
            assertEquals("4", result.metrics.first().value)
            assertEquals("14", result.metrics.single { it.label == R.string.live_total_repetitions }.value)
            assertEquals("2 / 3", result.metrics.single { it.label == R.string.live_current_set }.value)
            assertEquals("02:05", result.metrics.single { it.label == R.string.live_session_duration }.value)
        }
    }

    @Test fun `rest shows completed set instead of reset zero and never auto starts`() {
        val result = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.RESTING,
            currentSetRepetitions = 0, completedSetRepetitions = listOf(10)), null, emptyList())
        assertEquals(LiveMetric("10", R.string.live_completed_repetitions, R.string.exercise_repetition_unit), result.metrics.first())
        assertTrue(result.controls.any { it.event == WorkoutUserEvent.START_NEXT_SET && it.enabled })
    }

    @Test fun `pause and rest display snapshots of total session time`() {
        listOf(WorkoutSessionProgress.MEASURING, WorkoutSessionProgress.PAUSED, WorkoutSessionProgress.RESTING).forEach { progress ->
            val result = repetitionLiveDisplay(state().copy(progress = progress, durationMs = 61000), null, emptyList())
            assertEquals("01:01", result.metrics.single { it.label == R.string.live_session_duration }.value)
        }
    }

    @Test fun `pending and confirmed failed saves show immutable candidate time and counts`() {
        val candidate = WorkoutSaveCandidate("c", state().goal, 2, listOf(10), 3, Instant.EPOCH, Instant.EPOCH, 65000)
        listOf(WorkoutSessionProgress.SAVE_PENDING, WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE).forEach { progress ->
            val result = repetitionLiveDisplay(state().copy(progress = progress, durationMs = 999000,
                currentSetRepetitions = 9, saveCandidate = candidate), null, emptyList())
            assertEquals("01:05", result.metrics.single { it.label == R.string.live_candidate_duration }.value)
            assertEquals("13", result.metrics.single { it.label == R.string.live_total_repetitions }.value)
        }
    }

    @Test fun `unknown pending results block all actions and confirmed failure permits only safe return without adapter`() {
        val attempt = WorkoutSaveAttempt("c", "r", WorkoutSaveStatus.OUTCOME_UNKNOWN)
        val unknown = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.SAVE_PENDING, saveAttempt = attempt), null, emptyList())
        assertEquals(R.string.live_save_unknown, unknown.status)
        assertTrue(unknown.controls.isEmpty())
        val failed = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE,
            saveAttempt = attempt.copy(status = WorkoutSaveStatus.NOT_SAVED_CONFIRMED)), null, emptyList())
        assertEquals(listOf(WorkoutUserEvent.RETURN_TO_WORKOUT), failed.controls.filter { it.enabled }.map { it.event })
        assertFalse(failed.controls.single { it.event == WorkoutUserEvent.RETRY_SAVE }.enabled)
    }

    @Test fun `finished uses outcome snapshot and late conflict takes priority without losing it`() {
        val outcome = WorkoutSessionOutcome(WorkoutEndReason.GOAL_COMPLETED, state().goal, 3, listOf(10,10,10), 0,
            Instant.EPOCH, Instant.EPOCH, 125000)
        val finished = state().copy(progress = WorkoutSessionProgress.FINISHED, outcome = outcome, durationMs = 999999)
        val result = repetitionLiveDisplay(finished, PoseTrackingStatus.NO_POSE, listOf(feedback("squat_too_shallow")))
        assertEquals(R.string.live_goal_completed, result.title)
        assertEquals("02:05", result.metrics.single { it.label == R.string.live_record_duration }.value)
        assertEquals("30", result.metrics.single { it.label == R.string.live_total_repetitions }.value)
        val conflict = repetitionLiveDisplay(finished.copy(saveConflict = WorkoutSaveConflict("c", "r", WorkoutSaveStatus.SAVED,
            WorkoutSaveStatus.NOT_SAVED_CONFIRMED)), PoseTrackingStatus.TRACKING, emptyList())
        assertEquals(R.string.live_conflict, conflict.status)
        assertTrue(conflict.controls.isEmpty())
        assertEquals(result.metrics, conflict.metrics)
    }

    @Test fun `plank displays accepted runtime hold not repetition targets or raw lifetime count`() {
        val result = plankLiveDisplay(PlankSessionState(progress = WorkoutSessionProgress.PAUSED,
            acceptedHoldDurationMs = 12500, durationMs = 65000), PoseTrackingStatus.TRACKING,
            listOf(feedback("PLANK_KNEE_BENT")))
        assertEquals(listOf(R.string.live_hold_duration, R.string.live_active_exercise_duration), result.metrics.map { it.label })
        assertEquals("12.5", result.metrics.first().value)
        assertTrue(result.feedback.isEmpty())
        assertTrue(result.controls.none { it.event == WorkoutUserEvent.START_NEXT_SET })
    }

    @Test fun `missing session exposes no actions and formatter supports long sessions`() {
        assertTrue(repetitionLiveDisplay(null, null, emptyList()).controls.isEmpty())
        assertTrue(plankLiveDisplay(null, null, emptyList()).controls.isEmpty())
        assertEquals("120:00", formatSessionDuration(7200000))
    }
    @Test fun `four exercise corrections use the same actual code and resource for voice and visual feedback`() {
        listOf(
            Triple(ExerciseType.SQUAT, "squat_too_shallow", R.string.live_feedback_squat_depth),
            Triple(ExerciseType.LUNGE, "LUNGE_EXCESSIVE_FORWARD_LEAN", R.string.live_feedback_lunge_lean),
            Triple(ExerciseType.PUSH_UP, "PUSHUP_BODY_MISALIGNMENT", R.string.live_feedback_pushup_alignment)
        ).forEach { (type, code, message) ->
            val result = repetitionLiveDisplay(state(type).copy(progress = WorkoutSessionProgress.MEASURING),
                PoseTrackingStatus.TRACKING, listOf(feedback(code)), 1)
            assertEquals(code, result.speechCommand?.code)
            assertEquals(message, result.speechCommand?.message)
            assertEquals(result.feedback.first().message, result.speechCommand?.message)
        }
        val plank = plankLiveDisplay(PlankSessionState(progress = WorkoutSessionProgress.MEASURING),
            PoseTrackingStatus.TRACKING, listOf(feedback("PLANK_KNEE_BENT")), 1)
        assertEquals("PLANK_KNEE_BENT", plank.speechCommand?.code)
        assertEquals(R.string.live_feedback_plank_knee, plank.speechCommand?.message)
        assertEquals(plank.feedback.first().message, plank.speechCommand?.message)
    }
}
