package com.scare.app.presentation.exercise.plank

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.analysis.plank.PlankPhase
import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutEventDisposition

class PlankExerciseViewModel(
    private val dispatchResult: ((() -> Unit) -> Unit) = { action ->
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else { Handler(Looper.getMainLooper()).post { action() }; Unit }
    }
) : ViewModel() {
    @Volatile private var runtime: PlankHoldRuntime? = null
    @Volatile private var isClosed = false
    var uiState by mutableStateOf(PlankExerciseUiState())
        private set

    /** Configure/events/publication run on the UI owner thread; capture may run on CameraX. */
    fun configureSession(clock: SessionClock, poseQualityThresholds: PoseQualityThresholds,
        thresholds: PlankThresholds = PlankThresholds.INITIAL, config: PlankSessionConfig? = null,
        preparationDelayMs: Long? = null, recoveryDelayMs: Long? = preparationDelayMs, guideCameraView: Boolean = false) {
        check(!isClosed)
        checkReplaceable()
        runtime?.close()
        runtime = PlankHoldRuntime(clock, PlankAnalyzer(poseQualityThresholds, config?.thresholds ?: thresholds),
            config, preparationDelayMs, recoveryDelayMs, poseQualityThresholds.takeIf { guideCameraView })
        uiState = PlankExerciseUiState(session = runtime?.snapshot())
    }

    fun capturePoseInput(timestampMs: Long): PoseInputToken? =
        if (isClosed) null else runtime?.captureInput(timestampMs)

    internal fun diagnosticSnapshot() = runtime?.diagnosticSnapshot()

    /** There is deliberately no unsourced analysis entry point. */
    fun onSourcedPoseFrame(frame: PoseFrame, token: PoseInputToken?) {
        if (isClosed) return
        dispatchResult {
            if (!isClosed) {
                val active = runtime
                val result = active?.onFrame(frame, token)
                if (result != null) {
                    val session = active.snapshot()
                    uiState = PlankExerciseUiState(result.trackingStatus, result.phase as? PlankPhase,
                        session.acceptedHoldDurationMs, result.feedback, session, result.timestampMs)
                }
            }
        }
    }

    fun onUserEvent(event: WorkoutUserEvent): WorkoutEventDisposition? {
        if (isClosed) return null
        val active = runtime ?: return null
        val disposition = active.onUserEvent(event)
        publishSession(active)
        return disposition
    }

    fun refreshSessionState() {
        if (!isClosed) runtime?.let(::publishSession)
    }

    fun reset() {
        check(!isClosed)
        checkReplaceable()
        runtime?.close()
        runtime = null
        uiState = PlankExerciseUiState()
    }

    override fun onCleared() {
        isClosed = true
        runtime?.close()
        super.onCleared()
    }

    private fun checkReplaceable() {
        check(runtime?.snapshot()?.sessionStatus != ExerciseSessionStatus.ACTIVE) {
            "Use session events to finish an active workout"
        }
    }

    private fun publishSession(active: PlankHoldRuntime) {
        val session = active.snapshot()
        uiState = uiState.copy(holdDurationMs = session.acceptedHoldDurationMs, session = session)
    }
}
