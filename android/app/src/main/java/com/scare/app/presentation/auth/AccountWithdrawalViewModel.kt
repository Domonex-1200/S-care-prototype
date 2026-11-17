package com.scare.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.auth.LogoutContext
import com.scare.app.data.repository.AccountWithdrawalRepository
import com.scare.app.data.repository.AccountWithdrawalResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AccountWithdrawalStage { INFO, CONFIRMING, SUBMITTING, RESULT, LOCAL_CONFIRMING }
data class AccountWithdrawalUiState(val open: Boolean = false, val revision: Long = -1,
    val stage: AccountWithdrawalStage = AccountWithdrawalStage.INFO, val result: AccountWithdrawalResult? = null)

/** Confirmation is separate from entering the screen. Terminal responses remain across close/reopen. */
class AccountWithdrawalViewModel(private val repository: AccountWithdrawalRepository, val session: InMemoryAuthSession,
    private val canWithdraw: () -> Boolean, private val onSessionEnded: (serverConfirmed: Boolean) -> Unit,
    private val requestScope: CoroutineScope? = null) : ViewModel() {
    private val mutable = MutableStateFlow(AccountWithdrawalUiState())
    val state = mutable.asStateFlow()
    private var context: LogoutContext? = null
    private var generation = 0L
    private var job: Job? = null
    fun open() {
        val current = session.logoutContext() ?: return
        if (!canWithdraw()) return
        if (context?.let(session::isAccountContextCurrent) == true) {
            mutable.value = state.value.copy(open = true); return
        }
        generation++; job?.cancel(); context = current
        mutable.value = AccountWithdrawalUiState(open = true, revision = current.revision)
    }
    fun close() {
        if (state.value.stage == AccountWithdrawalStage.SUBMITTING) return
        mutable.value = state.value.copy(open = false, stage = if (state.value.result != null)
            AccountWithdrawalStage.RESULT else AccountWithdrawalStage.INFO)
    }
    fun requestConfirmation() {
        if (!state.value.open || state.value.stage != AccountWithdrawalStage.INFO || !valid()) return
        mutable.value = state.value.copy(stage = AccountWithdrawalStage.CONFIRMING)
    }
    fun cancelConfirmation() {
        if (state.value.stage == AccountWithdrawalStage.CONFIRMING)
            mutable.value = state.value.copy(stage = AccountWithdrawalStage.INFO)
        else if (state.value.stage == AccountWithdrawalStage.LOCAL_CONFIRMING)
            mutable.value = state.value.copy(stage = AccountWithdrawalStage.RESULT)
    }
    fun confirm() {
        if (!state.value.open || state.value.stage != AccountWithdrawalStage.CONFIRMING || !valid()) return
        val captured = context ?: return
        val attempt = ++generation
        mutable.value = state.value.copy(stage = AccountWithdrawalStage.SUBMITTING)
        job = (requestScope ?: viewModelScope).launch {
            if (attempt != generation || !session.isAccountContextCurrent(captured)) return@launch
            val result = repository.withdraw()
            if (attempt != generation) return@launch
            if (!session.isAccountContextCurrent(captured)) {
                context = null
                mutable.value = AccountWithdrawalUiState()
                return@launch
            }
            if (result == AccountWithdrawalResult.WITHDRAWN && canWithdraw()) finish(captured, true)
            else mutable.value = state.value.copy(stage = AccountWithdrawalStage.RESULT, result = result)
        }
    }
    fun requestLocalExit() {
        if (!state.value.open || state.value.stage != AccountWithdrawalStage.RESULT || !valid()) return
        mutable.value = state.value.copy(stage = AccountWithdrawalStage.LOCAL_CONFIRMING)
    }
    fun confirmLocalExit() {
        if (!state.value.open || state.value.stage != AccountWithdrawalStage.LOCAL_CONFIRMING || !valid()) return
        finish(checkNotNull(context), serverConfirmed = state.value.result == AccountWithdrawalResult.WITHDRAWN)
    }
    private fun valid() = context?.let(session::isAccountContextCurrent) == true && canWithdraw()
    private fun finish(captured: LogoutContext, serverConfirmed: Boolean) {
        if (!session.clearAccountIfCurrent(captured)) return
        context = null
        mutable.value = AccountWithdrawalUiState()
        onSessionEnded(serverConfirmed)
    }
    override fun onCleared() { generation++; job?.cancel(); super.onCleared() }
}
