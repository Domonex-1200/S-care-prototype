package com.scare.app.presentation.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.repository.RecordSaveResult
import com.scare.app.presentation.records.CompletedRecordPersistence
import com.scare.app.presentation.records.completedRecordSaveUiState
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.CameraView
import com.scare.app.data.settings.WorkoutPreferences
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.WorkoutDiagnosticSnapshot
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.WorkoutSessionState
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.presentation.exercise.plank.PlankSessionConfig
import com.scare.app.presentation.exercise.plank.PlankSessionState

enum class ExerciseDestination { HOME, SELECTION, MY, DETAIL, GOAL_SETUP, PLANK_SETUP, PLANK_CUSTOM_CRITERIA, SESSION, RESULT }

/** An immutable start request; the store is allocated only after an explicit valid start. */
class ExerciseSessionEntry internal constructor(val exerciseType: ExerciseType, val goal: RepetitionWorkoutGoal?,
    val plankConfig: PlankSessionConfig? = null, val preparationSeconds: Int = 5,
    val restSeconds: Int = 30, val recoverySeconds: Int = 3, val automaticNextSet: Boolean = false,
    internal val selectedView: CameraView? = null) {
    init {
        require(if (exerciseType == ExerciseType.PLANK) goal == null && plankConfig != null
            else goal?.exerciseType == exerciseType && plankConfig == null)
        require(canSelectWorkoutView(exerciseType, selectedView))
    }
    val viewModelStore = ViewModelStore()
}

/** Owns navigation, setup and final-record handoff; exercise analysis stays in exercise ViewModels. */
class ExerciseNavigationViewModel(
    private val recordPersistence: CompletedRecordPersistence? = null,
    private val requestScope: kotlinx.coroutines.CoroutineScope? = null,
    private val readPreferences: (() -> WorkoutPreferences)? = null
) : ViewModel() {
    private var defaults = WorkoutPreferences()
    fun applyWorkoutDefaults(value: WorkoutPreferences) { defaults = value.bounded() }
    private fun currentPreferences() = readPreferences?.invoke()?.bounded() ?: defaults
    private var accountScope: String? = null
    fun accountChanged(scope: String?) {
        if (scope == null) return // Reauthentication may restore the same account's pending result.
        if (accountScope != null && accountScope != scope) {
            sessionEntry?.viewModelStore?.clear()
            sessionEntry = null
            result = null
            completedDiagnostics = null
            recordSaveSnapshot = null
            recordSaveResult = null
            isRecordSaveInFlight = false
            selectedExerciseType = null
            destination = ExerciseDestination.HOME
        }
        accountScope = scope
    }
    var recordSaveSnapshot by mutableStateOf<RecordSaveSnapshot?>(null)
        private set
    internal var completedDiagnostics by mutableStateOf<WorkoutDiagnosticSnapshot?>(null)
    var recordSaveResult by mutableStateOf<RecordSaveResult?>(null)
        private set
    var isRecordSaveInFlight by mutableStateOf(false)
        private set

    val recordSaveUiState get() = completedRecordSaveUiState(
        recordPersistence != null, isRecordSaveInFlight, recordSaveResult)

    /** Optional production adapter; no token/address means no fabricated server save. */
    fun retryCompletedRecordSave() {
        val persistence = recordPersistence ?: return
        val snapshot = recordSaveSnapshot ?: return
        if (!recordSaveUiState.canRetry) return
        isRecordSaveInFlight = true
        (requestScope ?: viewModelScope).launch {
            try {
                val result = try {
                    persistence.save(snapshot)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    RecordSaveResult.OutcomeUnknown()
                }
                if (recordSaveSnapshot === snapshot) recordSaveResult = result
            } finally {
                if (recordSaveSnapshot === snapshot) isRecordSaveInFlight = false
            }
        }
    }

    private fun prepareRecordSave(create: () -> RecordSaveSnapshot) {
        val snapshot = try { create() } catch (_: IllegalArgumentException) {
            recordSaveSnapshot = null
            recordSaveResult = RecordSaveResult.InvalidSummary
            isRecordSaveInFlight = false
            return // Invalid wire summary must never invalidate the completed local Result.
        }
        recordSaveSnapshot = snapshot
        recordSaveResult = null
        isRecordSaveInFlight = false
        retryCompletedRecordSave()
    }
    var destination by mutableStateOf(ExerciseDestination.HOME)
        private set
    var selectedExerciseType by mutableStateOf<ExerciseType?>(null)
        private set
    var goalDraft by mutableStateOf(RepetitionGoalDraft())
        private set
    var plankSetupDraft by mutableStateOf(PlankSetupDraft())
        private set
    var sessionEntry by mutableStateOf<ExerciseSessionEntry?>(null)
        private set

    var result by mutableStateOf<ExerciseResultSnapshot?>(null)
        private set

    /** Root tabs never allocate or discard a session owner. */
    fun openExerciseSelection(): Boolean {
        if (destination !in listOf(ExerciseDestination.HOME, ExerciseDestination.SELECTION, ExerciseDestination.MY) ||
            sessionEntry != null || result != null) return false
        destination = ExerciseDestination.SELECTION
        return true
    }

    fun openHome(): Boolean {
        if (destination !in listOf(ExerciseDestination.HOME, ExerciseDestination.SELECTION, ExerciseDestination.MY) ||
            sessionEntry != null || result != null) return false
        destination = ExerciseDestination.HOME
        return true
    }

    fun openMy(): Boolean {
        if (destination !in listOf(ExerciseDestination.HOME, ExerciseDestination.SELECTION, ExerciseDestination.MY) ||
            sessionEntry != null || result != null) return false
        destination = ExerciseDestination.MY
        return true
    }

    /** Handoff: a Home shortcut opens only the selected exercise guide, never its runtime. */
    fun selectHomeExercise(type: ExerciseType): Boolean {
        if (destination != ExerciseDestination.HOME || !openExerciseSelection()) return false
        return selectExercise(type)
    }

    /** Capture final data before releasing the owner. Repeated or stale handoffs are rejected. */
    fun showResult(entry: ExerciseSessionEntry, state: WorkoutSessionState): Boolean {
        if (destination != ExerciseDestination.SESSION || sessionEntry !== entry ||
            state.goal != entry.goal) return false
        val snapshot = exerciseResultSnapshot(state) ?: return false
        prepareRecordSave { RecordSaveSnapshot.from(checkNotNull(state.outcome)) }
        result = snapshot
        sessionEntry = null
        selectedExerciseType = null
        destination = ExerciseDestination.RESULT
        entry.viewModelStore.clear()
        return true
    }

    fun finishResult(): Boolean {
        if (destination != ExerciseDestination.RESULT) return false
        if (recordPersistence != null && recordSaveSnapshot != null && recordSaveResult !is RecordSaveResult.Saved)
            return false
        result = null
        completedDiagnostics = null
        recordSaveSnapshot = null
        recordSaveResult = null
        isRecordSaveInFlight = false
        destination = ExerciseDestination.SELECTION
        return true
    }

    /** Restore an account-scoped durable save after process death or reauthentication. */
    fun restorePending(snapshot: RecordSaveSnapshot) {
        if (sessionEntry != null || result != null) {
            if (recordSaveSnapshot?.candidateId == snapshot.candidateId) retryCompletedRecordSave()
            return
        }
        val request = snapshot.request
        val type = ExerciseType.valueOf(request.exerciseType)
        result = ExerciseResultSnapshot(type, if (type == ExerciseType.PLANK)
            ExerciseResultPerformance.Hold(checkNotNull(request.holdDurationMs)) else
            ExerciseResultPerformance.Repetitions(checkNotNull(request.repetitionCount)),
            request.sessionDetails?.sets?.count { it.status == "COMPLETED" } ?: 0, request.durationMs)
        recordSaveSnapshot = snapshot
        recordSaveResult = null
        destination = ExerciseDestination.RESULT
        retryCompletedRecordSave()
    }

    fun selectExercise(exerciseType: ExerciseType): Boolean {
        if (destination != ExerciseDestination.SELECTION || sessionEntry != null) return false
        selectedExerciseType = exerciseType
        val settings = currentPreferences()
        goalDraft = RepetitionGoalDraft(settings.repetitions.toString(), settings.sets.toString())
        plankSetupDraft = PlankSetupDraft(settings.plankSeconds.toString(), settings.sets.toString())
        destination = ExerciseDestination.DETAIL
        return true
    }

    fun continueFromDetail(): Boolean {
        if (destination != ExerciseDestination.DETAIL) return false
        val type = selectedExerciseType ?: return false
        if (type == ExerciseType.PLANK) destination = ExerciseDestination.PLANK_SETUP
        else destination = ExerciseDestination.GOAL_SETUP
        return true
    }

    fun editPlankHold(value: String) {
        if (destination == ExerciseDestination.PLANK_SETUP) plankSetupDraft = plankSetupDraft.copy(holdSeconds = value)
    }
    fun editPlankSets(value: String) {
        if (destination == ExerciseDestination.PLANK_SETUP) plankSetupDraft = plankSetupDraft.copy(sets = value)
    }
    fun adjustPlankHold(delta: Int) {
        if (destination == ExerciseDestination.PLANK_SETUP) plankSetupDraft = plankSetupDraft.adjustHold(delta)
    }
    fun adjustPlankSets(delta: Int) {
        if (destination == ExerciseDestination.PLANK_SETUP) plankSetupDraft = plankSetupDraft.adjustSets(delta)
    }
    fun openPlankCustomCriteria(): Boolean {
        if (destination != ExerciseDestination.PLANK_SETUP) return false
        destination = ExerciseDestination.PLANK_CUSTOM_CRITERIA
        return true
    }
    fun startPlankSession(): Boolean {
        if (destination != ExerciseDestination.PLANK_SETUP || selectedExerciseType != ExerciseType.PLANK || sessionEntry != null)
            return false
        val config = plankSetupDraft.configOrNull()?.copy(
            thresholds = com.scare.app.analysis.plank.PlankThresholds.CAMERA_PILOT,
            maxObservationGapMs = PlankSessionConfig.CAMERA_MAX_OBSERVATION_GAP_MS
        ) ?: return false
        val settings = currentPreferences()
        sessionEntry = ExerciseSessionEntry(ExerciseType.PLANK, null, config, settings.preparationSeconds,
            settings.restSeconds, settings.recoverySeconds, settings.automaticNextSet)
        destination = ExerciseDestination.SESSION
        return true
    }

    fun showPlankResult(entry: ExerciseSessionEntry, state: PlankSessionState): Boolean {
        if (destination != ExerciseDestination.SESSION || sessionEntry !== entry ||
            entry.exerciseType != ExerciseType.PLANK || state.config != entry.plankConfig) return false
        val snapshot = exerciseResultSnapshot(state) ?: return false
        prepareRecordSave { RecordSaveSnapshot.from(checkNotNull(state.outcome)) }
        result = snapshot
        sessionEntry = null
        selectedExerciseType = null
        destination = ExerciseDestination.RESULT
        entry.viewModelStore.clear()
        return true
    }
    fun editRepetitions(value: String) {
        if (destination == ExerciseDestination.GOAL_SETUP) goalDraft = goalDraft.copy(repetitions = value)
    }

    fun editSets(value: String) {
        if (destination == ExerciseDestination.GOAL_SETUP) goalDraft = goalDraft.copy(sets = value)
    }

    fun adjustRepetitions(delta: Int) {
        if (destination == ExerciseDestination.GOAL_SETUP) goalDraft = goalDraft.adjustRepetitions(delta)
    }

    fun adjustSets(delta: Int) {
        if (destination == ExerciseDestination.GOAL_SETUP) goalDraft = goalDraft.adjustSets(delta)
    }

    fun startRepetitionSession(selectedView: CameraView? = null): Boolean {
        if (destination != ExerciseDestination.GOAL_SETUP || !goalDraft.isValid) return false
        val type = selectedExerciseType ?: return false
        if (type == ExerciseType.PLANK || !canSelectWorkoutView(type, selectedView)) return false
        val goal = RepetitionWorkoutGoal(type, checkNotNull(goalDraft.repetitionsValue), checkNotNull(goalDraft.setsValue))
        enterSession(type, goal, if (type == ExerciseType.SQUAT) CameraView.SIDE else null)
        return true
    }

    fun backBeforeSession(): Boolean = when (destination) {
        ExerciseDestination.DETAIL -> {
            selectedExerciseType = null
            destination = ExerciseDestination.SELECTION
            true
        }
        ExerciseDestination.GOAL_SETUP, ExerciseDestination.PLANK_SETUP -> { destination = ExerciseDestination.DETAIL; true }
        ExerciseDestination.PLANK_CUSTOM_CRITERIA -> { destination = ExerciseDestination.PLANK_SETUP; true }
        else -> false
    }

    private fun enterSession(type: ExerciseType, goal: RepetitionWorkoutGoal?, selectedView: CameraView?) {
        check(sessionEntry == null)
        val settings = currentPreferences()
        sessionEntry = ExerciseSessionEntry(type, goal, preparationSeconds = settings.preparationSeconds,
            restSeconds = settings.restSeconds, recoverySeconds = settings.recoverySeconds,
            automaticNextSet = settings.automaticNextSet, selectedView = selectedView)
        destination = ExerciseDestination.SESSION
    }

    fun returnToSelection(status: ExerciseSessionStatus?, hasSaveConflict: Boolean = false): Boolean {
        if (!canLeaveExercise(status, hasSaveConflict)) return false
        val previous = sessionEntry ?: return false
        sessionEntry = null
        selectedExerciseType = null
        destination = ExerciseDestination.SELECTION
        previous.viewModelStore.clear()
        return true
    }

    override fun onCleared() {
        sessionEntry?.viewModelStore?.clear()
        super.onCleared()
    }
}

private fun canSelectWorkoutView(type: ExerciseType, view: CameraView?): Boolean =
    view == null || type == ExerciseType.SQUAT && view == CameraView.SIDE

internal fun canLeaveExercise(status: ExerciseSessionStatus?, hasSaveConflict: Boolean = false) =
    !hasSaveConflict && (status == ExerciseSessionStatus.IDLE ||
        status == ExerciseSessionStatus.COMPLETED || status == ExerciseSessionStatus.CANCELLED)

/** Back reuses existing confirmation events, never synthesizes a finish/discard. */
internal fun exerciseBackEvent(progress: WorkoutSessionProgress): WorkoutUserEvent? = when (progress) {
    WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.MEASURING,
    WorkoutSessionProgress.PAUSED, WorkoutSessionProgress.RESTING -> WorkoutUserEvent.REQUEST_EXIT
    WorkoutSessionProgress.EXIT_CONFIRMING -> WorkoutUserEvent.CONTINUE_WORKOUT
    WorkoutSessionProgress.DISCARD_CONFIRMING -> WorkoutUserEvent.CANCEL_DISCARD
    else -> null // Save/unresolved states consume Back without dropping the session.
}
