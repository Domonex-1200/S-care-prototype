package com.scare.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import com.scare.app.camera.CameraPreviewScreen
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.presentation.navigation.AppNavigationViewModel
import com.scare.app.presentation.navigation.ExerciseDestination
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.presentation.navigation.ExerciseSessionEntry
import com.scare.app.ui.components.LocalAiCoachNavigation
import com.scare.app.ui.components.LocalManagementNavigation
import com.scare.app.ui.exercise.ExerciseApp
import com.scare.app.ui.my.ManagementScreen
import com.scare.app.ui.exercise.exerciseViewModelFactory
import com.scare.app.ui.records.RecordsRootScreen

/** Thin root switch: never allocates an exercise owner for Records. */
@Composable
fun ScareApp(
    appNavigation: AppNavigationViewModel,
    exerciseNavigation: ExerciseNavigationViewModel,
    modifier: Modifier = Modifier,
    factoryProvider: (ExerciseSessionEntry) -> ViewModelProvider.Factory = ::exerciseViewModelFactory,
    cameraContent: @Composable (Modifier, (Long) -> PoseInputToken?, (PoseFrame, PoseInputToken?) -> Unit) -> Unit =
        { cameraModifier, input, result -> CameraPreviewScreen(modifier = cameraModifier,
            workoutInputProvider = input, onSourcedPoseFrame = result) },
    recordsViewModel: com.scare.app.presentation.records.RecordsViewModel? = null,
    myProfileViewModel: com.scare.app.presentation.my.MyProfileViewModel? = null,
    onLogout: (() -> Unit)? = null,
    onChangePassword: (() -> Unit)? = null,
    onWithdraw: (() -> Unit)? = null,
    aiFeedback: com.scare.app.presentation.records.AiFeedbackViewModel? = null
) {
    val profileState = myProfileViewModel?.state?.collectAsState()?.value
    // Also protect against a stale app-root selection if the core flow has advanced independently.
    val coreIsRoot = exerciseNavigation.destination in setOf(
        ExerciseDestination.HOME, ExerciseDestination.SELECTION, ExerciseDestination.MY) &&
        exerciseNavigation.sessionEntry == null && exerciseNavigation.result == null
    val canNavigate = coreIsRoot && profileState?.edit == null
    CompositionLocalProvider(
        LocalAiCoachNavigation provides (if (canNavigate) ({ appNavigation.openAiCoach(exerciseNavigation); Unit }) else null),
        LocalManagementNavigation provides (if (canNavigate && myProfileViewModel != null)
            ({ appNavigation.openManagement(exerciseNavigation); Unit }) else null)
    ) {
    if (appNavigation.isManagementOpen && coreIsRoot && myProfileViewModel != null) {
        ManagementScreen(myProfileViewModel,
            onHome = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.HOME) },
            onExercises = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.SELECTION) },
            onRecords = { appNavigation.openRecords(exerciseNavigation) },
            onMy = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.MY) }, modifier = modifier)
    } else if (appNavigation.isAiCoachOpen && coreIsRoot) {
        com.scare.app.ui.records.AiCoachScreen(recordsViewModel, aiFeedback,
            home = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.HOME) },
            exercises = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.SELECTION) },
            openRecords = { appNavigation.openRecords(exerciseNavigation) },
            my = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.MY) }, modifier = modifier,
            initialRecordId = appNavigation.coachRecordId)
    } else if (appNavigation.isRecordsOpen && coreIsRoot) {
        RecordsRootScreen(onHome = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.HOME) },
            onExercises = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.SELECTION) },
            onMy = { appNavigation.openCoreRoot(exerciseNavigation, ExerciseDestination.MY) }, modifier = modifier, records = recordsViewModel, aiFeedback = aiFeedback,
            onOpenAnalysis = { id -> appNavigation.openAiCoach(exerciseNavigation, id) })
    } else {
        ExerciseApp(exerciseNavigation, modifier, factoryProvider, cameraContent,
            onOpenRecords = { appNavigation.openRecords(exerciseNavigation) }, myProfileViewModel = myProfileViewModel, onLogout = onLogout, onChangePassword = onChangePassword, onWithdraw = onWithdraw, aiFeedback = aiFeedback,
            onOpenAnalysis = { id -> appNavigation.openAiCoach(exerciseNavigation, id) },
            recordsViewModel = recordsViewModel)
    }
    }
}
