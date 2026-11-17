package com.scare.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.auth.LogoutContext
import com.scare.app.data.repository.AuthRepository
import com.scare.app.data.repository.AuthResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class LogoutStage { NONE, CONFIRMING, SUBMITTING, FAILED, LOCAL_CONFIRMING, BLOCKED }
data class LogoutUiState(val stage: LogoutStage = LogoutStage.NONE, val authRevision: Long = -1)

/** Only a 204 confirms server revocation. Local-only exit never makes that claim. */
class LogoutViewModel(private val repository: AuthRepository, val session: InMemoryAuthSession,
    private val canLogout: () -> Boolean, private val onLoggedOut: (localOnly: Boolean) -> Unit,
    private val requestScope: CoroutineScope? = null) : ViewModel() {
    private val mutable = MutableStateFlow(LogoutUiState())
    val state = mutable.asStateFlow()
    private var context: LogoutContext? = null
    private var job: Job? = null
    private var generation = 0L

    fun requestLogout() {
        val current = session.logoutContext() ?: return
        if (state.value.stage != LogoutStage.NONE && context?.let(session::isCurrent) == true) return
        generation++; job?.cancel()
        context = current
        mutable.value = LogoutUiState(if (canLogout()) LogoutStage.CONFIRMING else LogoutStage.BLOCKED, current.revision)
    }
    fun cancel() {
        if (state.value.stage == LogoutStage.SUBMITTING) return
        generation++; context = null
        mutable.value = LogoutUiState()
    }
    fun confirm() {
        if (state.value.stage !in setOf(LogoutStage.CONFIRMING, LogoutStage.FAILED)) return
        val captured = validContext() ?: return
        val attempt = ++generation
        mutable.value = LogoutUiState(LogoutStage.SUBMITTING, captured.revision)
        job = (requestScope ?: viewModelScope).launch {
            // The input context is captured before dispatch, never read from a later session.
            if (attempt != generation || !session.isCurrent(captured)) return@launch
            val result = repository.logout(captured.refreshToken)
            if (attempt != generation) return@launch
            if (!session.isCurrent(captured)) {
                context = null
                mutable.value = LogoutUiState()
                return@launch
            }
            if (!canLogout()) {
                mutable.value = LogoutUiState(LogoutStage.BLOCKED, captured.revision)
            } else if (result is AuthResult.Success) {
                finish(captured, localOnly = false)
            } else {
                mutable.value = LogoutUiState(LogoutStage.FAILED, captured.revision)
            }
        }
    }
    fun requestLocalLogout() {
        if (state.value.stage != LogoutStage.FAILED) return
        val captured = validContext() ?: return
        mutable.value = LogoutUiState(LogoutStage.LOCAL_CONFIRMING, captured.revision)
    }
    fun cancelLocalLogout() {
        if (state.value.stage != LogoutStage.LOCAL_CONFIRMING) return
        val captured = validContext() ?: return
        mutable.value = LogoutUiState(LogoutStage.FAILED, captured.revision)
    }
    fun confirmLocalLogout() {
        if (state.value.stage != LogoutStage.LOCAL_CONFIRMING) return
        val captured = validContext() ?: return
        finish(captured, localOnly = true)
    }
    private fun validContext(): LogoutContext? {
        val captured = context ?: return null
        if (!session.isCurrent(captured)) { cancel(); return null }
        if (!canLogout()) {
            mutable.value = LogoutUiState(LogoutStage.BLOCKED, captured.revision)
            return null
        }
        return captured
    }
    private fun finish(captured: LogoutContext, localOnly: Boolean) {
        if (!session.clearIfCurrent(captured)) return
        context = null
        mutable.value = LogoutUiState()
        onLoggedOut(localOnly)
    }
    override fun onCleared() { generation++; job?.cancel(); super.onCleared() }
}
