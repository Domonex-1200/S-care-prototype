package com.scare.app.presentation.my

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.remote.UserProfileResponse
import com.scare.app.data.repository.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class MyProfileStatus { LOADING, CONTENT, ERROR, UNAUTHENTICATED }
data class MyProfileUiState(val status: MyProfileStatus = MyProfileStatus.LOADING,
    val profile: UserProfileResponse? = null, val authRevision: Long = 0, val edit: ProfileEditState? = null,
    val linkingGoogle: Boolean = false, val googleLinkFailure: Int? = null)

/** Owns canonical profile and an independent edit draft. Auth notifications remain token-free. */
class MyProfileViewModel(private val repository: UserProfileRepository,
    val authRevision: StateFlow<Long>, private val requestScope: CoroutineScope? = null,
    internal val bodyMeasurements: BodyMeasurementRepository? = null,
    internal val mealDiary: MealDiaryRepository? = null) : ViewModel() {
    private val mutable = MutableStateFlow(MyProfileUiState(authRevision = authRevision.value))
    val state = mutable.asStateFlow()
    private var editBase: UserProfileResponse? = null
    private var entered = false
    private var generation = 0L
    private var request: Job? = null
    private var contextJob: Job? = null

    fun enter() {
        if (entered) return
        entered = true
        reset(authRevision.value)
        contextJob = (requestScope ?: viewModelScope).launch {
            authRevision.collect { revision ->
                if (entered && state.value.authRevision != revision) {
                    reset(revision)
                    refresh()
                }
            }
        }
        refresh()
    }
    fun leave() {
        entered = false
        contextJob?.cancel()
        reset(authRevision.value)
    }
    private fun reset(revision: Long) {
        editBase = null
        generation++
        request?.cancel()
        request = null
        mutable.value = MyProfileUiState(authRevision = revision)
    }
    fun refresh() {
        if (!entered || request?.isActive == true || state.value.edit != null) return
        val revision = authRevision.value
        val current = ++generation
        mutable.value = MyProfileUiState(authRevision = revision)
        request = (requestScope ?: viewModelScope).launch {
            val result = repository.getMyProfile()
            if (!entered || current != generation || revision != authRevision.value) return@launch
            val status = when (result) {
                is UserProfileReadResult.Content -> MyProfileStatus.CONTENT
                UserProfileReadResult.Unauthenticated, UserProfileReadResult.AuthContextChanged -> MyProfileStatus.UNAUTHENTICATED
                else -> MyProfileStatus.ERROR
            }
            mutable.value = MyProfileUiState(status,
                (result as? UserProfileReadResult.Content)?.profile, revision)
        }
    }
    fun linkGoogle(idToken: String) {
        val base = state.value.profile ?: return
        val revision = authRevision.value
        if (!entered || request?.isActive == true || state.value.authRevision != revision) return
        val current = ++generation
        mutable.value = state.value.copy(linkingGoogle = true, googleLinkFailure = null)
        request = (requestScope ?: viewModelScope).launch {
            val result = repository.linkGoogle(idToken)
            if (!entered || current != generation || revision != authRevision.value) return@launch
            if (result is UserProfileReadResult.Content && result.profile.id == base.id &&
                result.profile.provider == com.scare.app.data.remote.ProfileProvider.GOOGLE) {
                mutable.value = state.value.copy(profile = result.profile, linkingGoogle = false)
            } else {
                mutable.value = state.value.copy(linkingGoogle = false,
                    googleLinkFailure = (result as? UserProfileReadResult.Rejected)?.status ?: 0)
            }
        }
    }

    fun beginEdit() {
        beginEditing(false)
    }
    fun beginBodyEdit() {
        beginEditing(true)
    }
    private fun beginEditing(bodyOnly: Boolean) {
        if (!entered || state.value.status != MyProfileStatus.CONTENT || state.value.edit != null || state.value.linkingGoogle ||
            state.value.authRevision != authRevision.value) return
        val profile = state.value.profile ?: return
        generation++; request?.cancel(); request = null
        editBase = profile
        mutable.value = state.value.copy(edit = ProfileEditState(ProfileEditDraft.from(profile), bodyOnly = bodyOnly))
    }
    fun changeNickname(value: String) = changeDraft { it.copy(nickname = value) }
    fun changeGender(value: com.scare.app.data.remote.ProfileGender?) = changeDraft { it.copy(gender = value) }
    fun changeHeight(value: String) = changeDraft { it.copy(height = value) }
    fun changeWeight(value: String) = changeDraft { it.copy(weight = value) }
    fun changeBirthDate(value: String) = changeDraft { it.copy(birthDate = value.filter { c -> c in '0'..'9' }.take(8)) }
    private fun changeDraft(change: (ProfileEditDraft) -> ProfileEditDraft) {
        val edit = state.value.edit ?: return
        if (edit.saving || state.value.authRevision != authRevision.value) return
        mutable.value = state.value.copy(edit = edit.copy(draft = change(edit.draft), problem = null))
    }
    fun cancelEdit() {
        if (state.value.edit?.saving == true) return
        editBase = null
        mutable.value = state.value.copy(edit = null)
    }
    fun saveEdit() {
        val edit = state.value.edit ?: return
        val base = editBase ?: return
        if (!entered || edit.saving || state.value.authRevision != authRevision.value) return
        val validation = edit.draft.validate(base)
        if (validation.problem != null) {
            mutable.value = state.value.copy(edit = edit.copy(problem = validation.problem))
            return
        }
        val update = requireNotNull(validation.request)
        if (!update.hasChanges) { cancelEdit(); return }
        val current = ++generation
        val revision = state.value.authRevision
        mutable.value = state.value.copy(edit = edit.copy(saving = true, problem = null))
        request = (requestScope ?: viewModelScope).launch {
            if (!entered || current != generation || revision != authRevision.value) return@launch
            val result = repository.updateMyProfile(update)
            if (!entered || current != generation || revision != authRevision.value) return@launch
            if (result is UserProfileReadResult.Content && result.profile.id == base.id && result.profile.email == base.email) {
                editBase = null
                mutable.value = MyProfileUiState(MyProfileStatus.CONTENT, result.profile, revision)
            } else {
                val problem = when (result) {
                    UserProfileReadResult.Unauthenticated, UserProfileReadResult.AuthContextChanged -> ProfileEditProblem.UNAUTHENTICATED
                    UserProfileReadResult.NetworkUnavailable -> ProfileEditProblem.NETWORK
                    UserProfileReadResult.NotConfigured -> ProfileEditProblem.NOT_CONFIGURED
                    is UserProfileReadResult.Rejected -> when (result.status) {
                        400 -> ProfileEditProblem.VALIDATION_REJECTED
                        403 -> ProfileEditProblem.FORBIDDEN
                        else -> ProfileEditProblem.SERVER
                    }
                    else -> ProfileEditProblem.INVALID_RESPONSE
                }
                mutable.value = state.value.copy(edit = edit.copy(saving = false, problem = problem))
            }
        }
    }
    override fun onCleared() {
        leave()
        super.onCleared()
    }
}
