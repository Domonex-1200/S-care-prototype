package com.scare.app.ui.exercise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scare.app.ui.theme.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.scare.app.R
import com.scare.app.ui.components.ScarePrimaryButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.analysis.squat.SquatThresholds
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.analysis.lunge.LungeThresholds
import com.scare.app.analysis.pushup.PushUpAnalyzer
import com.scare.app.analysis.pushup.PushUpThresholds
import com.scare.app.camera.CameraPreviewScreen
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.session.AndroidSessionClock
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.WorkoutDiagnosticSnapshot
import com.scare.app.ui.exercise.live.LocalWorkoutDiagnostics
import com.scare.app.ui.exercise.live.MeasurementDiagnosticsButton
import com.scare.app.presentation.exercise.squat.SquatExerciseViewModel
import com.scare.app.presentation.exercise.squat.SquatExerciseViewModelFactory
import com.scare.app.presentation.exercise.lunge.LungeExerciseViewModel
import com.scare.app.presentation.exercise.lunge.LungeExerciseViewModelFactory
import com.scare.app.presentation.exercise.pushup.PushUpExerciseViewModel
import com.scare.app.presentation.exercise.pushup.PushUpExerciseViewModelFactory
import com.scare.app.ui.exercise.plank.PlankSetupScreen
import com.scare.app.ui.exercise.plank.PlankCustomCriteriaScreen
import com.scare.app.presentation.exercise.plank.PlankSessionState
import com.scare.app.presentation.exercise.plank.PlankExerciseViewModel
import com.scare.app.presentation.exercise.plank.PlankExerciseViewModelFactory
import com.scare.app.presentation.navigation.ExerciseDestination
import com.scare.app.presentation.navigation.ExerciseSessionEntry
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.presentation.navigation.canLeaveExercise
import com.scare.app.presentation.navigation.exerciseBackEvent
import com.scare.app.session.WorkoutSessionState
import com.scare.app.presentation.navigation.canPresentExerciseResult
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.ui.home.HomeScreen
import com.scare.app.ui.my.MyScreen
import com.scare.app.ui.exercise.squat.SquatExerciseScreen
import com.scare.app.ui.exercise.lunge.LungeExerciseScreen
import com.scare.app.ui.exercise.pushup.PushUpExerciseScreen
import com.scare.app.ui.exercise.plank.PlankExerciseScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Pre-session screens own no exercise resources. Only a validated start allocates a session entry. */
@Composable
fun ExerciseApp(
    navigation: ExerciseNavigationViewModel,
    modifier: Modifier = Modifier,
    factoryProvider: (ExerciseSessionEntry) -> ViewModelProvider.Factory = ::exerciseViewModelFactory,
    cameraContent: @Composable (Modifier, (Long) -> PoseInputToken?, (PoseFrame, PoseInputToken?) -> Unit) -> Unit =
        { cameraModifier, input, result ->
            CameraPreviewScreen(modifier = cameraModifier, workoutInputProvider = input, onSourcedPoseFrame = result)
        },
    onOpenRecords: (() -> Unit)? = null,
    myProfileViewModel: com.scare.app.presentation.my.MyProfileViewModel? = null,
    onLogout: (() -> Unit)? = null,
    onChangePassword: (() -> Unit)? = null,
    onWithdraw: (() -> Unit)? = null,
    aiFeedback: com.scare.app.presentation.records.AiFeedbackViewModel? = null,
    onOpenAnalysis: ((Long) -> Unit)? = null,
    recordsViewModel: com.scare.app.presentation.records.RecordsViewModel? = null
) {
    when (navigation.destination) {
        ExerciseDestination.HOME -> {
            HomeScreen(onOpenExercises = { navigation.openExerciseSelection() },
                onExerciseSelected = { navigation.selectHomeExercise(it) }, modifier = modifier,
                onOpenMy = { navigation.openMy() }, onOpenRecords = onOpenRecords,
                records = recordsViewModel, onOpenWorkout = onOpenAnalysis)
            return
        }
        ExerciseDestination.SELECTION -> {
            BackHandler { navigation.openHome() }
            ExerciseSelectionScreen(onExerciseSelected = { navigation.selectExercise(it) }, modifier = modifier,
                onHome = { navigation.openHome() }, onMy = { navigation.openMy() }, onOpenRecords = onOpenRecords)
            return
        }
        ExerciseDestination.MY -> {
            BackHandler { navigation.openHome() }
            if (myProfileViewModel != null) {
                com.scare.app.ui.my.ConnectedMyScreen(myProfileViewModel, onHome = { navigation.openHome() },
                    onExercises = { navigation.openExerciseSelection() }, modifier = modifier, onOpenRecords = onOpenRecords, onLogout = onLogout, onChangePassword = onChangePassword, onWithdraw = onWithdraw)
            } else {
                MyScreen(onHome = { navigation.openHome() },
                onExercises = { navigation.openExerciseSelection() }, modifier = modifier, onOpenRecords = onOpenRecords, onLogout = onLogout, onChangePassword = onChangePassword, onWithdraw = onWithdraw)
            }
            return
        }
        ExerciseDestination.DETAIL -> {
            BackHandler { navigation.backBeforeSession() }
            ExerciseDetailScreen(checkNotNull(navigation.selectedExerciseType),
                onBack = { navigation.backBeforeSession() }, onContinue = { navigation.continueFromDetail() }, modifier = modifier)
            return
        }
        ExerciseDestination.GOAL_SETUP -> {
            BackHandler { navigation.backBeforeSession() }
            val type = checkNotNull(navigation.selectedExerciseType)
            ExerciseGoalSetupScreen(type, navigation.goalDraft,
                navigation::editRepetitions, navigation::editSets, navigation::adjustRepetitions, navigation::adjustSets,
                onBack = { navigation.backBeforeSession() }, onStart = { navigation.startRepetitionSession() },
                modifier = modifier)
            return
        }
        ExerciseDestination.PLANK_SETUP -> {
            BackHandler { navigation.backBeforeSession() }
            PlankSetupScreen(navigation.plankSetupDraft, navigation::editPlankHold, navigation::editPlankSets,
                navigation::adjustPlankHold, navigation::adjustPlankSets,
                onBack = { navigation.backBeforeSession() },
                onStart = { navigation.startPlankSession() }, modifier = modifier)
            return
        }
        ExerciseDestination.PLANK_CUSTOM_CRITERIA -> {
            BackHandler { navigation.backBeforeSession() }
            PlankCustomCriteriaScreen(onBack = { navigation.backBeforeSession() }, modifier = modifier)
            return
        }
        ExerciseDestination.RESULT -> {
            val result = checkNotNull(navigation.result)
            com.scare.app.ui.exercise.live.WorkoutCompletionSpeech(navigation.recordSaveSnapshot?.candidateId
                ?: "${navigation.result?.exerciseType}/${navigation.result?.durationMs}",
                navigation.result?.finalSetRepetitions)
            BackHandler { navigation.finishResult() }
            val savedId = (navigation.recordSaveResult as? com.scare.app.data.repository.RecordSaveResult.Saved)?.record?.recordId
            val openCoach: (() -> Unit)? = if (savedId != null && aiFeedback != null && onOpenAnalysis != null) {
                { if (navigation.finishResult()) onOpenAnalysis(savedId) }
            } else null
            ExerciseResultScreen(result, onDone = { navigation.finishResult() }, modifier = modifier,
                saveState = navigation.recordSaveUiState, onRetrySave = navigation::retryCompletedRecordSave,
                aiContent = {
                    navigation.completedDiagnostics?.let { report ->
                        if (report.repetitionsWithHeelLift > 0) {
                            Text(stringResource(R.string.exercise_result_squat_heel, report.repetitionsWithHeelLift),
                                color = ScareWarning, style = ScareBody)
                        }
                        MeasurementDiagnosticsButton({ report })
                    }
                    if (savedId != null && aiFeedback != null) {
                        com.scare.app.ui.records.ResultCoachSummary(aiFeedback, savedId, result.exerciseType)
                    }
                }, showMeasurements = false, onOpenCoach = openCoach)
            return
        }
        ExerciseDestination.SESSION -> Unit
    }
    val entry = checkNotNull(navigation.sessionEntry)
    key(entry) {
        val provider = remember(entry) { ViewModelProvider(entry.viewModelStore, factoryProvider(entry)) }
        when (entry.exerciseType) {
            ExerciseType.SQUAT -> {
                val vm = remember(provider) { provider[SquatExerciseViewModel::class.java] }
                if (!SessionResultHandoff(entry, checkNotNull(vm.uiState.session), navigation, vm::diagnosticSnapshot)) {
                    SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                        { checkNotNull(vm.uiState.session).progress }, { vm.uiState.session?.saveConflict != null },
                        navigation, entry, { vm.onUserEvent(it) }, vm::refreshSessionState, vm::diagnosticSnapshot, modifier) { screenModifier ->
                        SquatExerciseScreen(vm.uiState, onEvent = { vm.onUserEvent(it) }, modifier = screenModifier,
                            selectedView = entry.selectedView,
                            cameraContent = { cameraModifier ->
                                cameraContent(cameraModifier, vm::capturePoseInput, vm::onSourcedPoseFrame)
                            })
                    }
                }
            }
            ExerciseType.LUNGE -> {
                val vm = remember(provider) { provider[LungeExerciseViewModel::class.java] }
                if (!SessionResultHandoff(entry, checkNotNull(vm.uiState.session), navigation, vm::diagnosticSnapshot)) {
                    SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                        { checkNotNull(vm.uiState.session).progress }, { vm.uiState.session?.saveConflict != null },
                        navigation, entry, { vm.onUserEvent(it) }, vm::refreshSessionState, vm::diagnosticSnapshot, modifier) { screenModifier ->
                        LungeExerciseScreen(vm.uiState, onEvent = { vm.onUserEvent(it) }, modifier = screenModifier,
                            cameraContent = { cameraModifier ->
                                cameraContent(cameraModifier, vm::capturePoseInput, vm::onSourcedPoseFrame)
                            })
                    }
                }
            }
            ExerciseType.PUSH_UP -> {
                val vm = remember(provider) { provider[PushUpExerciseViewModel::class.java] }
                if (!SessionResultHandoff(entry, checkNotNull(vm.uiState.session), navigation, vm::diagnosticSnapshot)) {
                    SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                        { checkNotNull(vm.uiState.session).progress }, { vm.uiState.session?.saveConflict != null },
                        navigation, entry, { vm.onUserEvent(it) }, vm::refreshSessionState, vm::diagnosticSnapshot, modifier) { screenModifier ->
                        PushUpExerciseScreen(vm.uiState, onEvent = { vm.onUserEvent(it) }, modifier = screenModifier,
                            cameraContent = { cameraModifier ->
                                cameraContent(cameraModifier, vm::capturePoseInput, vm::onSourcedPoseFrame)
                            })
                    }
                }
            }
            ExerciseType.PLANK -> {
                val vm = remember(provider) { provider[PlankExerciseViewModel::class.java] }
                val state = checkNotNull(vm.uiState.session)
                if (canPresentExerciseResult(state)) {
                    LaunchedEffect(entry, state) {
                        val report = vm.diagnosticSnapshot()
                        if (navigation.showPlankResult(entry, state)) navigation.completedDiagnostics = report
                    }
                } else SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                    { checkNotNull(vm.uiState.session).progress }, { false },
                    navigation, entry, { vm.onUserEvent(it) }, vm::refreshSessionState, vm::diagnosticSnapshot, modifier) { screenModifier ->
                    PlankExerciseScreen(vm.uiState, onEvent = { vm.onUserEvent(it) }, modifier = screenModifier,
                        cameraContent = { cameraModifier ->
                            cameraContent(cameraModifier, vm::capturePoseInput, vm::onSourcedPoseFrame)
                        })
                }
            }
        }
    }
}

/** A completed session no longer composes CameraPreview or its duration refresh effect. */
@Composable
private fun SessionResultHandoff(
    entry: ExerciseSessionEntry,
    state: WorkoutSessionState,
    navigation: ExerciseNavigationViewModel,
    diagnostics: () -> WorkoutDiagnosticSnapshot?
): Boolean {
    if (!canPresentExerciseResult(state)) return false
    LaunchedEffect(entry, state) {
        val report = diagnostics()
        if (navigation.showResult(entry, state)) navigation.completedDiagnostics = report
    }
    return true
}
@Composable
private fun SessionNavigationBoundary(
    status: () -> ExerciseSessionStatus,
    progress: () -> WorkoutSessionProgress,
    hasSaveConflict: () -> Boolean,
    navigation: ExerciseNavigationViewModel,
    entry: ExerciseSessionEntry,
    onEvent: (WorkoutUserEvent) -> Unit,
    refresh: () -> Unit,
    diagnostics: () -> WorkoutDiagnosticSnapshot?,
    modifier: Modifier,
    content: @Composable (Modifier) -> Unit
) {
    val canLeave = canLeaveExercise(status(), hasSaveConflict())
    val returnToSelection = { navigation.returnToSelection(status(), hasSaveConflict()); Unit }
    BackHandler {
        // Re-read current state at click time; do not rely on a prior composition snapshot.
        if (canLeaveExercise(status(), hasSaveConflict())) returnToSelection()
        else if (!hasSaveConflict()) exerciseBackEvent(progress())?.let(onEvent)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, navigation.sessionEntry) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && progress() in setOf(
                    WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.MEASURING))
                onEvent(WorkoutUserEvent.PAUSE)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycleOwner, navigation.sessionEntry) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                refresh()
                delay(250)
            }
        }
    }
    Surface(modifier.fillMaxSize().testTag("session_boundary"), color = ScareBackground) {
        Column(Modifier.fillMaxSize()) {
            androidx.compose.runtime.CompositionLocalProvider(com.scare.app.camera.LocalCameraInterruption provides
                { onEvent(WorkoutUserEvent.CAMERA_CHANGED) },
                com.scare.app.ui.exercise.live.LocalSetRestOptions provides
                    com.scare.app.ui.exercise.live.SetRestOptions(entry.restSeconds, entry.automaticNextSet),
                LocalWorkoutDiagnostics provides diagnostics
            ) {
                content(Modifier.fillMaxWidth().weight(1f).then(
                    if (canLeave) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier))
            }
            if (canLeave) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center) {
                    ScarePrimaryButton(stringResource(R.string.exercise_result_done), returnToSelection,
                        Modifier.widthIn(max = 420.dp).fillMaxWidth().testTag("session_return"))
                }
            }
        }
    }
}

/** Existing factories configure only the selected ViewModel, on its first creation. */
internal fun exerciseViewModelFactory(entry: ExerciseSessionEntry): ViewModelProvider.Factory {
    val type = entry.exerciseType
    val quality = PoseQualityThresholds(minVisibility = 0.5f, minPresence = 0.5f)
    val clock = AndroidSessionClock()
    // Initialize + START only in Factory.create; retained ViewModels never execute this again.
    return when (type) {
        ExerciseType.SQUAT -> SquatExerciseViewModelFactory(SquatAnalyzer(quality, SquatThresholds.CAMERA_PILOT)) {
            it.configureSession(checkNotNull(entry.goal), clock, quality, SquatThresholds.CAMERA_PILOT,
                preparationDelayMs = entry.preparationSeconds * 1000L, recoveryDelayMs = entry.recoverySeconds * 1000L,
                guideCameraView = true, selectedView = entry.selectedView)
            it.onUserEvent(WorkoutUserEvent.START)
        }
        ExerciseType.LUNGE -> LungeExerciseViewModelFactory(LungeAnalyzer(quality, LungeThresholds.CAMERA_PILOT)) {
            it.configureSession(checkNotNull(entry.goal), clock, quality, LungeThresholds.CAMERA_PILOT,
                preparationDelayMs = entry.preparationSeconds * 1000L, recoveryDelayMs = entry.recoverySeconds * 1000L,
                guideCameraView = true)
            it.onUserEvent(WorkoutUserEvent.START)
        }
        ExerciseType.PUSH_UP -> PushUpExerciseViewModelFactory(PushUpAnalyzer(quality, PushUpThresholds.CAMERA_PILOT)) {
            it.configureSession(checkNotNull(entry.goal), clock, quality, PushUpThresholds.CAMERA_PILOT,
                preparationDelayMs = entry.preparationSeconds * 1000L, recoveryDelayMs = entry.recoverySeconds * 1000L,
                guideCameraView = true)
            it.onUserEvent(WorkoutUserEvent.START)
        }
        ExerciseType.PLANK -> PlankExerciseViewModelFactory {
            it.configureSession(clock, quality, config = checkNotNull(entry.plankConfig),
                preparationDelayMs = entry.preparationSeconds * 1000L, recoveryDelayMs = entry.recoverySeconds * 1000L,
                guideCameraView = true)
            it.onUserEvent(WorkoutUserEvent.START)
        }
    }
}
