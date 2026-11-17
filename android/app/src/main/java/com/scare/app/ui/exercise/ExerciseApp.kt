package com.scare.app.ui.exercise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.analysis.pushup.PushUpAnalyzer
import com.scare.app.camera.CameraPreviewScreen
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.exercise.session.AndroidSessionClock
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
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
import com.scare.app.ui.routine.ConnectedRoutineFlow
import com.scare.app.ui.routine.RoutineFlow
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
    routines: com.scare.app.data.repository.RoutineRepository? = null,
    aiFeedback: com.scare.app.presentation.records.AiFeedbackViewModel? = null
) {
    when (navigation.destination) {
        ExerciseDestination.HOME -> {
            var routinesOpen by rememberSaveable { mutableStateOf(false) }
            if (routinesOpen) {
                if (routines == null) RoutineFlow(onExit = { routinesOpen = false }, modifier = modifier)
                else ConnectedRoutineFlow(routines, onExit = { routinesOpen = false }, modifier = modifier)
                return
            }
            HomeScreen(onOpenExercises = { navigation.openExerciseSelection() },
                onExerciseSelected = { navigation.selectHomeExercise(it) }, modifier = modifier,
                onOpenMy = { navigation.openMy() }, onOpenRecords = onOpenRecords,
                onOpenRoutines = { routinesOpen = true })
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
            ExerciseGoalSetupScreen(checkNotNull(navigation.selectedExerciseType), navigation.goalDraft,
                navigation::editRepetitions, navigation::editSets, navigation::adjustRepetitions, navigation::adjustSets,
                onBack = { navigation.backBeforeSession() }, onStart = { navigation.startRepetitionSession() }, modifier = modifier)
            return
        }
        ExerciseDestination.PLANK_SETUP -> {
            BackHandler { navigation.backBeforeSession() }
            PlankSetupScreen(navigation.plankSetupDraft, navigation::editPlankHold, navigation::editPlankSets,
                navigation::adjustPlankHold, navigation::adjustPlankSets,
                onBack = { navigation.backBeforeSession() }, onCustom = { navigation.openPlankCustomCriteria() },
                onStart = { navigation.startPlankSession() }, modifier = modifier)
            return
        }
        ExerciseDestination.PLANK_CUSTOM_CRITERIA -> {
            BackHandler { navigation.backBeforeSession() }
            PlankCustomCriteriaScreen(onBack = { navigation.backBeforeSession() }, modifier = modifier)
            return
        }
        ExerciseDestination.RESULT -> {
            com.scare.app.ui.exercise.live.WorkoutCompletionSpeech(navigation.recordSaveSnapshot?.candidateId
                ?: "${navigation.result?.exerciseType}/${navigation.result?.durationMs}")
            BackHandler { navigation.finishResult() }
            ExerciseResultScreen(checkNotNull(navigation.result), onDone = { navigation.finishResult() }, modifier = modifier,
                saveState = navigation.recordSaveUiState, onRetrySave = navigation::retryCompletedRecordSave,
                aiContent = {
                    val saved = navigation.recordSaveResult as? com.scare.app.data.repository.RecordSaveResult.Saved
                    if (saved != null && aiFeedback != null) com.scare.app.ui.records.AiFeedbackPanel(aiFeedback, saved.record.recordId)
                })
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
                if (!SessionResultHandoff(entry, checkNotNull(vm.uiState.session), navigation)) {
                    SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                        { checkNotNull(vm.uiState.session).progress }, { vm.uiState.session?.saveConflict != null },
                        navigation, { vm.onUserEvent(it) }, vm::refreshSessionState, modifier) { screenModifier ->
                        SquatExerciseScreen(vm.uiState, onEvent = { vm.onUserEvent(it) }, modifier = screenModifier,
                            cameraContent = { cameraModifier ->
                                cameraContent(cameraModifier, vm::capturePoseInput, vm::onSourcedPoseFrame)
                            })
                    }
                }
            }
            ExerciseType.LUNGE -> {
                val vm = remember(provider) { provider[LungeExerciseViewModel::class.java] }
                if (!SessionResultHandoff(entry, checkNotNull(vm.uiState.session), navigation)) {
                    SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                        { checkNotNull(vm.uiState.session).progress }, { vm.uiState.session?.saveConflict != null },
                        navigation, { vm.onUserEvent(it) }, vm::refreshSessionState, modifier) { screenModifier ->
                        LungeExerciseScreen(vm.uiState, onEvent = { vm.onUserEvent(it) }, modifier = screenModifier,
                            cameraContent = { cameraModifier ->
                                cameraContent(cameraModifier, vm::capturePoseInput, vm::onSourcedPoseFrame)
                            })
                    }
                }
            }
            ExerciseType.PUSH_UP -> {
                val vm = remember(provider) { provider[PushUpExerciseViewModel::class.java] }
                if (!SessionResultHandoff(entry, checkNotNull(vm.uiState.session), navigation)) {
                    SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                        { checkNotNull(vm.uiState.session).progress }, { vm.uiState.session?.saveConflict != null },
                        navigation, { vm.onUserEvent(it) }, vm::refreshSessionState, modifier) { screenModifier ->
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
                    LaunchedEffect(entry, state) { navigation.showPlankResult(entry, state) }
                } else SessionNavigationBoundary({ checkNotNull(vm.uiState.session).sessionStatus },
                    { checkNotNull(vm.uiState.session).progress }, { false },
                    navigation, { vm.onUserEvent(it) }, vm::refreshSessionState, modifier) { screenModifier ->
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
    navigation: ExerciseNavigationViewModel
): Boolean {
    if (!canPresentExerciseResult(state)) return false
    LaunchedEffect(entry, state) { navigation.showResult(entry, state) }
    return true
}
@Composable
private fun SessionNavigationBoundary(
    status: () -> ExerciseSessionStatus,
    progress: () -> WorkoutSessionProgress,
    hasSaveConflict: () -> Boolean,
    navigation: ExerciseNavigationViewModel,
    onEvent: (WorkoutUserEvent) -> Unit,
    refresh: () -> Unit,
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
        if (canLeave) Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp)) {
            TextButton(onClick = returnToSelection, modifier = Modifier.heightIn(min = 48.dp).testTag("session_return"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.textButtonColors(containerColor = ScareSurface, contentColor = ScarePrimary)) {
                Text("운동 선택으로")
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(com.scare.app.camera.LocalCameraInterruption provides
            { onEvent(WorkoutUserEvent.CAMERA_CHANGED) }) {
            content(Modifier.fillMaxWidth().weight(1f).then(
                if (canLeave) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier))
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
        ExerciseType.SQUAT -> SquatExerciseViewModelFactory(SquatAnalyzer(quality)) {
            it.configureSession(checkNotNull(entry.goal), clock, quality, preparationDelayMs = entry.preparationSeconds * 1000L)
            it.onUserEvent(WorkoutUserEvent.START)
        }
        ExerciseType.LUNGE -> LungeExerciseViewModelFactory(LungeAnalyzer(quality)) {
            it.configureSession(checkNotNull(entry.goal), clock, quality, preparationDelayMs = entry.preparationSeconds * 1000L)
            it.onUserEvent(WorkoutUserEvent.START)
        }
        ExerciseType.PUSH_UP -> PushUpExerciseViewModelFactory(PushUpAnalyzer(quality)) {
            it.configureSession(checkNotNull(entry.goal), clock, quality, preparationDelayMs = entry.preparationSeconds * 1000L)
            it.onUserEvent(WorkoutUserEvent.START)
        }
        ExerciseType.PLANK -> PlankExerciseViewModelFactory {
            it.configureSession(clock, quality, config = checkNotNull(entry.plankConfig), preparationDelayMs = entry.preparationSeconds * 1000L)
            it.onUserEvent(WorkoutUserEvent.START)
        }
    }
}
