package com.scare.app.presentation.exercise.lunge

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.analysis.lunge.LungeThresholds
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.session.RepetitionAnalyzerBinding
import com.scare.app.presentation.exercise.session.WorkoutSessionRuntime
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutTransition

class LungeExerciseViewModel(
    private val analyzer: LungeAnalyzer,
    private val dispatchResult: ((() -> Unit) -> Unit) = { action ->
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else { Handler(Looper.getMainLooper()).post { action() }; Unit }
    }
) : ViewModel() {
    @Volatile private var runtime: WorkoutSessionRuntime? = null
    @Volatile private var isClosed = false

    var uiState by mutableStateOf(LungeExerciseUiState())
        private set

    var lastSessionTransition: WorkoutTransition? = null
        private set

    /** Unsourced diagnostics are permitted only before session configuration. */
    fun onPoseFrame(frame: PoseFrame) {
        if (isClosed || runtime != null) return
        val result = analyzer.analyze(frame)
        uiState = LungeExerciseUiState(
            trackingStatus = result.trackingStatus,
            phase = result.phase as? LungePhase,
            repetitionCount = result.repetitionCount ?: 0,
            feedback = result.feedback
        )
    }

    /** Configuration and user events belong to the ViewModel/UI owner thread. */
    fun configureSession(
        goal: RepetitionWorkoutGoal,
        clock: SessionClock,
        poseQualityThresholds: PoseQualityThresholds,
        thresholds: LungeThresholds = LungeThresholds.INITIAL, preparationDelayMs: Long? = null, recoveryDelayMs: Long? = preparationDelayMs,
        guideCameraView: Boolean = false
    ) {
        check(!isClosed)
        require(goal.exerciseType == ExerciseType.LUNGE)
        checkSessionCanBeReplaced()
        runtime?.close()
        runtime = WorkoutSessionRuntime(goal, clock, RepetitionAnalyzerBinding.lunge(poseQualityThresholds, thresholds),
            preparationDelayMs, recoveryDelayMs, poseQualityThresholds.takeIf { guideCameraView })
        lastSessionTransition = null
        uiState = LungeExerciseUiState(session = runtime?.snapshot())
    }

    /** Captures the original session/segment before asynchronous inference. */
    fun capturePoseInput(timestampMs: Long): PoseInputToken? =
        if (isClosed) null else runtime?.captureInput(timestampMs)

    internal fun diagnosticSnapshot() = runtime?.diagnosticSnapshot()

    fun onSourcedPoseFrame(frame: PoseFrame, token: PoseInputToken?) {
        if (isClosed) return
        dispatchResult {
            if (!isClosed) {
                val active = runtime
                val processed = active?.onFrame(frame, token)
                if (processed != null) {
                    lastSessionTransition = processed.transition
                    val session = active.snapshot()
                    uiState = LungeExerciseUiState(
                        trackingStatus = processed.analysis.trackingStatus,
                        phase = processed.analysis.phase as? LungePhase,
                        repetitionCount = session.totalRepetitions,
                        feedback = processed.analysis.feedback,
                        session = session,
                        analysisTimestampMs = processed.analysis.timestampMs
                    )
                }
            }
        }
    }

    fun onUserEvent(event: WorkoutUserEvent): WorkoutTransition? {
        if (isClosed) return null
        val active = runtime ?: return null
        val transition = active.onUserEvent(event)
        lastSessionTransition = transition
        publishSession(active)
        return transition
    }

    fun refreshSessionState() {
        if (isClosed) return
        runtime?.let(::publishSession)
    }

    /** Trusted adapter input, separate from user intents; no backend is implemented here. */
    fun acceptSaveResult(candidateId: String, requestId: String, status: WorkoutSaveStatus) {
        if (isClosed) return
        dispatchResult {
            if (!isClosed) {
                runtime?.let { active ->
                    lastSessionTransition = active.acceptSaveResult(candidateId, requestId, status)
                    publishSession(active)
                }
            }
        }
    }

    fun reset() {
        check(!isClosed)
        checkSessionCanBeReplaced()
        runtime?.close()
        runtime = null
        analyzer.reset()
        lastSessionTransition = null
        uiState = LungeExerciseUiState()
    }

    override fun onCleared() {
        isClosed = true
        runtime?.close()
        analyzer.reset()
        super.onCleared()
    }

    private fun publishSession(active: WorkoutSessionRuntime) {
        val session = active.snapshot()
        uiState = uiState.copy(repetitionCount = session.totalRepetitions, session = session)
    }

    private fun checkSessionCanBeReplaced() {
        val previous = runtime?.snapshot()
        check(previous?.sessionStatus != ExerciseSessionStatus.ACTIVE && previous?.saveConflict == null) {
            "Use session events to finish an active or unresolved workout"
        }
    }
}
