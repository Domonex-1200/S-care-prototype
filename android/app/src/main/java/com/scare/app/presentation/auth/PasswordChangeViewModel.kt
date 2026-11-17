package com.scare.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.auth.LogoutContext
import com.scare.app.data.repository.PasswordChangeRepository
import com.scare.app.data.repository.PasswordChangeResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class PasswordInputProblem { REQUIRED, CONFIRMATION, SAME, POLICY, BLOCKED }
/** Mirrors Backend PasswordPolicy; never applies the new policy to the current password. */
internal fun passwordInputProblem(current: String, replacement: String, confirmation: String): PasswordInputProblem? = when {
    current.isBlank() || replacement.isBlank() || confirmation.isBlank() -> PasswordInputProblem.REQUIRED
    replacement != confirmation -> PasswordInputProblem.CONFIRMATION
    current == replacement -> PasswordInputProblem.SAME
    !replacement.matches(Regex("^(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9])(?=.*[^a-zA-Z0-9])[!-~]{8,20}$")) -> PasswordInputProblem.POLICY
    else -> null
}
data class PasswordChangeUiState(val open: Boolean = false, val submitting: Boolean = false,
    val revision: Long = -1, val inputProblem: PasswordInputProblem? = null, val result: PasswordChangeResult? = null)

/** Passwords belong only to the disposable UI and in-flight call, never StateFlow/SavedState. */
class PasswordChangeViewModel(private val repository: PasswordChangeRepository, val session: InMemoryAuthSession,
    private val canChange: () -> Boolean, private val onChanged: () -> Unit,
    private val requestScope: CoroutineScope? = null) : ViewModel() {
    private val mutable = MutableStateFlow(PasswordChangeUiState())
    val state = mutable.asStateFlow()
    private var context: LogoutContext? = null
    private var generation = 0L
    private var job: Job? = null
    fun open() {
        val current = session.logoutContext() ?: return
        if (!canChange()) return
        if (context?.let(session::isAccountContextCurrent) == true) {
            mutable.value = state.value.copy(open = true)
            return
        }
        generation++; job?.cancel(); context = current
        mutable.value = PasswordChangeUiState(open = true, revision = current.revision)
    }
    fun close() {
        if (state.value.submitting) return
        // Retain uncertainty until this authentication context changes. Reopening must not resend.
        mutable.value = state.value.copy(open = false, inputProblem = null)
    }
    fun submit(current: String, replacement: String, confirmation: String) {
        val before = state.value
        val captured = context ?: return
        if (!before.open || before.submitting || before.result == PasswordChangeResult.OUTCOME_UNKNOWN || !session.isAccountContextCurrent(captured)) return
        if (!canChange()) {
            mutable.value = before.copy(inputProblem = PasswordInputProblem.BLOCKED); return
        }
        val problem = passwordInputProblem(current, replacement, confirmation)
        if (problem != null) { mutable.value = before.copy(inputProblem = problem); return }
        val attempt = ++generation
        mutable.value = before.copy(submitting = true, inputProblem = null, result = null)
        job = (requestScope ?: viewModelScope).launch {
            if (attempt != generation || !session.isAccountContextCurrent(captured)) return@launch
            val result = repository.change(current, replacement)
            if (attempt != generation) return@launch
            if (!session.isAccountContextCurrent(captured)) {
                context = null
                mutable.value = PasswordChangeUiState()
                return@launch
            }
            if (result == PasswordChangeResult.CHANGED && canChange() && session.clearAccountIfCurrent(captured)) {
                context = null
                mutable.value = PasswordChangeUiState()
                onChanged()
            } else {
                mutable.value = state.value.copy(submitting = false, result =
                    if (result == PasswordChangeResult.CHANGED) PasswordChangeResult.OUTCOME_UNKNOWN else result)
            }
        }
    }
    override fun onCleared() { generation++; job?.cancel(); super.onCleared() }
}
