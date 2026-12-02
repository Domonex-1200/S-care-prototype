package com.scare.app.presentation.exercise.squat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.analysis.squat.SquatPhase
import com.scare.app.pose.PoseFrame
import android.os.Handler
import android.os.Looper
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.squat.SquatThresholds
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.session.RepetitionAnalyzerBinding
import com.scare.app.presentation.exercise.session.WorkoutSessionRuntime
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutTransition

class SquatExerciseViewModel(
    private val analyzer: SquatAnalyzer,
    private val dispatchResult: ((() -> Unit) -> Unit) = { action ->
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else { Handler(Looper.getMainLooper()).post { action() }; Unit }
    }
) : ViewModel() {

    @Volatile private var runtime: WorkoutSessionRuntime? = null
    @Volatile private var isClosed = false

    var lastSessionTransition: WorkoutTransition? = null
        private set

    var uiState by mutableStateOf(
        SquatExerciseUiState()
    )
        private set

    fun onPoseFrame(
        frame: PoseFrame
    ) {
        // Legacy preview diagnostics remain available until a session is configured.
        // A raw callback must never be relabeled as belonging to the current segment.
        if (isClosed || runtime != null) return
        val result = analyzer.analyze(frame)

        uiState =
            SquatExerciseUiState(
                trackingStatus = result.trackingStatus,
                phase = result.phase as? SquatPhase,
                repetitionCount =
                    result.repetitionCount ?: 0,
                feedback = result.feedback
            )
    }

    /** Configuration and user events are called on the ViewModel/UI owner thread. */
    fun configureSession(
        goal: RepetitionWorkoutGoal,
        clock: SessionClock,
        poseQualityThresholds: PoseQualityThresholds,
        thresholds: SquatThresholds = SquatThresholds.INITIAL, preparationDelayMs: Long? = null, recoveryDelayMs: Long? = preparationDelayMs,
        guideCameraView: Boolean = false, selectedView: CameraView? = null
    ) {
        check(!isClosed)
        require(goal.exerciseType == ExerciseType.SQUAT)
        val previous = runtime?.snapshot()
        check(previous?.sessionStatus != ExerciseSessionStatus.ACTIVE && previous?.saveConflict == null) {
            "An active or unresolved session cannot be replaced"
        }
        runtime?.close()
        runtime = WorkoutSessionRuntime(goal, clock, RepetitionAnalyzerBinding.squat(poseQualityThresholds, thresholds),
            preparationDelayMs, recoveryDelayMs, poseQualityThresholds.takeIf { guideCameraView || selectedView != null }, selectedView)
        lastSessionTransition = null
        uiState = SquatExerciseUiState(session = runtime?.snapshot())
    }

    /** Safe on the capture thread; captures ownership before asynchronous inference. */
    fun capturePoseInput(timestampMs: Long): PoseInputToken? =
        if (isClosed) null else runtime?.captureInput(timestampMs)

    internal fun diagnosticSnapshot() = runtime?.diagnosticSnapshot()

    /** May arrive on MediaPipe's callback thread. Queued old results retain their original token. */
    fun onSourcedPoseFrame(frame: PoseFrame, token: PoseInputToken?) {
        if (isClosed) return
        dispatchResult {
            if (!isClosed) {
                val active = runtime
                val processed = active?.onFrame(frame, token)
                if (processed != null) {
                    lastSessionTransition = processed.transition
                    val session = active.snapshot()
                    uiState = SquatExerciseUiState(
                        trackingStatus = processed.analysis.trackingStatus,
                        phase = processed.analysis.phase as? SquatPhase,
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
        val session = active.snapshot()
        uiState = uiState.copy(repetitionCount = session.totalRepetitions, session = session)
        return transition
    }

    /** Future UI may request a fresh clock snapshot; no timer or completion event is created. */
    fun refreshSessionState() {
        if (isClosed) return
        val session = runtime?.snapshot() ?: return
        uiState = uiState.copy(repetitionCount = session.totalRepetitions, session = session)
    }

    /** For a trusted save adapter, not a user intent or a successful-save UI button. */
    fun acceptSaveResult(candidateId: String, requestId: String, status: WorkoutSaveStatus) {
        if (isClosed) return
        dispatchResult {
            if (!isClosed) {
                val active = runtime
                if (active != null) {
                    lastSessionTransition = active.acceptSaveResult(candidateId, requestId, status)
                    val session = active.snapshot()
                    uiState = uiState.copy(repetitionCount = session.totalRepetitions, session = session)
                }
            }
        }
    }

    fun reset() {
        val previous = runtime?.snapshot()
        check(previous?.sessionStatus != ExerciseSessionStatus.ACTIVE && previous?.saveConflict == null) {
            "Use session events to finish an active workout"
        }
        runtime?.close()
        runtime = null
        lastSessionTransition = null
        analyzer.reset()

        uiState =
            SquatExerciseUiState()
    }

    override fun onCleared() {
        isClosed = true
        runtime?.close()
        analyzer.reset()
        super.onCleared()
    }
}
