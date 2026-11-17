package com.scare.app.ui.exercise.live

import com.scare.app.R
import com.scare.app.analysis.common.*
import com.scare.app.presentation.exercise.plank.PlankSessionState
import com.scare.app.session.*
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.ui.exercise.exerciseCameraGuideResource
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CameraGuidanceTest {
    private val clock = object : SessionClock {
        override fun utcNow() = Instant.EPOCH
        override fun monotonicNowMs() = 0L
    }
    private val initial = WorkoutSessionController(RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 2), clock).state
    private val error = PostureFeedback(object : FeedbackCode { override val value = "squat_too_shallow" }, FeedbackSeverity.ERROR, null)
    private fun display(tracking: PoseTrackingStatus?, progress: WorkoutSessionProgress = WorkoutSessionProgress.MEASURING,
        feedback: List<PostureFeedback> = listOf(error)) = repetitionLiveDisplay(initial.copy(progress = progress), tracking, feedback, 1)

    @Test fun noPoseAndLowConfidenceGiveDifferentActionsWithoutPostureFeedback() {
        val missing = display(PoseTrackingStatus.NO_POSE)
        val low = display(PoseTrackingStatus.LOW_CONFIDENCE)
        assertEquals(R.string.camera_guide_no_pose, missing.cameraGuidance?.status)
        assertEquals(R.string.camera_guide_low_confidence, low.cameraGuidance?.status)
        listOf(missing, low).forEach { assertTrue(it.feedback.isEmpty()); assertNull(it.speechCommand); assertFalse(it.showsCurrentAnalysis) }
    }
    @Test fun pendingDoesNotInventTrackingAndReadyDoesNotClaimCameraResults() {
        assertEquals(R.string.camera_guide_pending, display(null).cameraGuidance?.status)
        assertEquals(R.string.camera_guide_before_start, display(PoseTrackingStatus.TRACKING, WorkoutSessionProgress.READY).cameraGuidance?.status)
    }
    @Test fun preparationAndMeasurementRemainDifferentEvenWhenRetainedTrackingIsPresent() {
        val preparing = display(PoseTrackingStatus.TRACKING, WorkoutSessionProgress.PREPARING)
        assertEquals(R.string.camera_guide_preparing, preparing.cameraGuidance?.status)
        assertFalse(preparing.showsCurrentAnalysis); assertTrue(preparing.feedback.isEmpty()); assertNull(preparing.speechCommand)
        val measuring = display(PoseTrackingStatus.TRACKING)
        assertEquals(R.string.camera_guide_tracking, measuring.cameraGuidance?.status)
        assertEquals(R.string.live_posture_error, measuring.status)
        assertEquals("squat_too_shallow", measuring.speechCommand?.code)
    }
    @Test fun trackingRecoveryOnlyDisplaysFeedbackFromTheCurrentAcceptedResult() {
        val first = display(PoseTrackingStatus.TRACKING)
        val lost = display(PoseTrackingStatus.NO_POSE)
        val recovered = display(PoseTrackingStatus.TRACKING, feedback = emptyList())
        assertFalse(first.feedback.isEmpty()); assertTrue(lost.feedback.isEmpty()); assertTrue(recovered.feedback.isEmpty())
        assertNull(recovered.speechCommand); assertEquals(R.string.live_measuring, recovered.status)
    }
    @Test fun inactiveStatesKeepExistingActionsAndHaveNoLiveTrackingGuide() {
        WorkoutSessionProgress.entries.filter { it !in setOf(WorkoutSessionProgress.READY, WorkoutSessionProgress.PREPARING,
            WorkoutSessionProgress.MEASURING) }.forEach { assertNull(display(PoseTrackingStatus.TRACKING, it).cameraGuidance) }
        assertEquals(WorkoutUserEvent.RESUME, display(null, WorkoutSessionProgress.PAUSED).controls.first().event)
        assertEquals(WorkoutUserEvent.START_NEXT_SET, display(null, WorkoutSessionProgress.RESTING).controls.first().event)
    }
    @Test fun allExercisesUseTheirOwnGuideResourcesAndPlankStaysHoldBased() {
        val expected = mapOf(ExerciseType.SQUAT to R.string.camera_guide_squat, ExerciseType.LUNGE to R.string.camera_guide_lunge,
            ExerciseType.PUSH_UP to R.string.camera_guide_pushup, ExerciseType.PLANK to R.string.camera_guide_plank)
        expected.forEach { (type, resource) -> assertEquals(resource, exerciseCameraGuideResource(type)) }
        for (type in listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP)) {
            val state = WorkoutSessionController(RepetitionWorkoutGoal(type, 3, 2), clock).state
            assertEquals(expected[type], repetitionLiveDisplay(state, null, emptyList()).cameraGuidance?.instruction)
        }
        val plank = plankLiveDisplay(PlankSessionState(progress = WorkoutSessionProgress.MEASURING, acceptedHoldDurationMs = 1234),
            PoseTrackingStatus.TRACKING, emptyList(), 1)
        assertEquals(expected[ExerciseType.PLANK], plank.cameraGuidance?.instruction)
        assertEquals(R.string.camera_guide_tracking, plank.cameraGuidance?.status)
    }
}
