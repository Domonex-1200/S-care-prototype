package com.scare.app.presentation.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/** Selects only the app root surface. The core owner retains all exercise/session state. */
class AppNavigationViewModel : ViewModel() {
    var isAiCoachOpen by mutableStateOf(false)
        private set
    var coachRecordId by mutableStateOf<Long?>(null)
        private set
    fun openAiCoach(core: ExerciseNavigationViewModel, recordId: Long? = null): Boolean {
        if (!canSwitchRoot(core)) return false
        isRecordsOpen = false
        isManagementOpen = false
        coachRecordId = recordId?.takeIf { it > 0 }
        isAiCoachOpen = true
        return true
    }
    var isRecordsOpen by mutableStateOf(false)
        private set

    var isManagementOpen by mutableStateOf(false)
        private set

    fun openManagement(core: ExerciseNavigationViewModel): Boolean {
        if (!canSwitchRoot(core)) return false
        isManagementOpen = true
        isRecordsOpen = false
        isAiCoachOpen = false
        coachRecordId = null
        return true
    }

    fun openRecords(core: ExerciseNavigationViewModel): Boolean {
        if (!canSwitchRoot(core)) return false
        isRecordsOpen = true
        isManagementOpen = false
        isAiCoachOpen = false
        return true
    }

    fun openCoreRoot(core: ExerciseNavigationViewModel, destination: ExerciseDestination): Boolean {
        if (!canSwitchRoot(core)) return false
        val accepted = when (destination) {
            ExerciseDestination.HOME -> core.openHome()
            ExerciseDestination.SELECTION -> core.openExerciseSelection()
            ExerciseDestination.MY -> core.openMy()
            else -> false
        }
        if (accepted) {
            isRecordsOpen = false
            isAiCoachOpen = false
            isManagementOpen = false
            coachRecordId = null
        }
        return accepted
    }

    /** Same boundary as root tabs: no active exercise, Result or pending save may be discarded. */
    fun canLogout(core: ExerciseNavigationViewModel) = canSwitchRoot(core) && !core.isRecordSaveInFlight &&
        core.recordSaveSnapshot == null

    fun resetAfterLogout(core: ExerciseNavigationViewModel) {
        check(canLogout(core))
        check(core.openHome())
        isRecordsOpen = false
        isAiCoachOpen = false
        isManagementOpen = false
        coachRecordId = null
    }

    private fun canSwitchRoot(core: ExerciseNavigationViewModel) =
        core.destination in setOf(ExerciseDestination.HOME, ExerciseDestination.SELECTION, ExerciseDestination.MY) &&
            core.sessionEntry == null && core.result == null
}
