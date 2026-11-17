package com.scare.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.repository.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

enum class AuthDestination { LOGIN, SIGNUP }
enum class AuthNotice { CODE_SENT, VERIFIED, SIGNUP_COMPLETE, LOCAL_LOGOUT, PASSWORD_CHANGED, ACCOUNT_WITHDRAWN, WITHDRAWAL_UNCONFIRMED }
data class AuthUiState(
    val destination: AuthDestination = AuthDestination.LOGIN,
    val submitting: Boolean = false,
    val emailVerified: Boolean = false,
    val signupEmail: String = "",
    val problem: AuthProblem? = null,
    val notice: AuthNotice? = null,
    val retryAfterSeconds: Long? = null
)

/** Owns request ordering, not credentials. Optional scope is a deterministic unit-test seam. */
class AuthViewModel(private val repository: AuthRepository, val session: InMemoryAuthSession,
    private val requestScope: CoroutineScope? = null) : ViewModel() {
    private val mutable = MutableStateFlow(AuthUiState())
    val state = mutable.asStateFlow()
    private var email = ""
    private var emailRevision = 0L
    private var verifiedEmail: String? = null
    private var job: Job? = null
    private var cooldownJob: Job? = null
    private var requestGeneration = 0L
    fun navigate(destination: AuthDestination) {
        if (state.value.submitting) return
        email = ""
        emailRevision++
        verifiedEmail = null
        mutable.value = AuthUiState(destination)
    }
    fun emailChanged(value: String) {
        if (email == value) return
        email = value
        emailRevision++
        verifiedEmail = null
        mutable.value = state.value.copy(signupEmail = value, emailVerified = false, notice = null, problem = null)
    }
    fun sendCode(value: String) {
        emailChanged(value)
        if (state.value.submitting) return
        verifiedEmail = null
        mutable.value = state.value.copy(emailVerified = false)
        val revision = emailRevision
        perform { when (val result = repository.sendVerificationCode(value)) {
            is AuthResult.Failure -> if (revision == emailRevision) problem(result.problem, result.retryAfterSeconds)
            is AuthResult.Success -> if (revision == emailRevision) {
                verifiedEmail = null
                mutable.value = state.value.copy(emailVerified = false, notice = AuthNotice.CODE_SENT)
            }
        } }
    }
    fun verifyCode(value: String, code: String) {
        emailChanged(value)
        val revision = emailRevision
        perform { when (val result = repository.verifyCode(value, code)) {
            is AuthResult.Failure -> if (revision == emailRevision) problem(result.problem, result.retryAfterSeconds)
            is AuthResult.Success -> if (revision == emailRevision) {
                verifiedEmail = value
                mutable.value = state.value.copy(emailVerified = true, notice = AuthNotice.VERIFIED)
            }
        } }
    }
    fun signup(value: String, password: String, confirmation: String) {
        if (state.value.submitting) return
        if (value.isBlank() || password.isBlank() || password != confirmation) {
            problem(AuthProblem.VALIDATION); return
        }
        if (verifiedEmail != value) { problem(AuthProblem.NOT_VERIFIED); return }
        perform { when (val result = repository.signup(value, password)) {
            is AuthResult.Failure -> problem(result.problem, result.retryAfterSeconds)
            is AuthResult.Success -> {
                verifiedEmail = null
                email = ""
                emailRevision++
                mutable.value = AuthUiState(notice = AuthNotice.SIGNUP_COMPLETE, submitting = true)
            }
        } }
    }
    fun login(value: String, password: String) {
        val revision = session.authContextRevision.value
        perform {
            val result = repository.login(value, password)
            if (revision != session.authContextRevision.value) return@perform
            when (result) {
                is AuthResult.Failure -> problem(result.problem, result.retryAfterSeconds)
                is AuthResult.Success -> session.activate(result.value)
            }
        }
    }
    fun resetAfterLogout(localOnly: Boolean) {
        requestGeneration++
        job?.cancel()
        email = ""
        emailRevision++
        verifiedEmail = null
        mutable.value = AuthUiState(notice = if (localOnly) AuthNotice.LOCAL_LOGOUT else null)
    }
    fun passwordChanged() {
        resetAfterLogout(false)
        mutable.value = state.value.copy(notice = AuthNotice.PASSWORD_CHANGED)
    }
    fun accountWithdrawalEnded(serverConfirmed: Boolean) {
        resetAfterLogout(false)
        mutable.value = state.value.copy(notice = if (serverConfirmed) AuthNotice.ACCOUNT_WITHDRAWN else AuthNotice.WITHDRAWAL_UNCONFIRMED)
    }
    private fun problem(value: AuthProblem, retryAfterSeconds: Long? = null) {
        mutable.value = state.value.copy(problem = value, notice = null, retryAfterSeconds = retryAfterSeconds)
        cooldownJob?.cancel()
        if (value == AuthProblem.RESEND_WAIT && retryAfterSeconds != null) {
            cooldownJob = (requestScope ?: viewModelScope).launch {
                while (state.value.problem == AuthProblem.RESEND_WAIT && (state.value.retryAfterSeconds ?: 0) > 0) {
                    delay(1000)
                    val remaining = (state.value.retryAfterSeconds ?: 0) - 1
                    if (state.value.problem == AuthProblem.RESEND_WAIT)
                        mutable.value = state.value.copy(retryAfterSeconds = remaining.takeIf { it > 0 },
                            problem = AuthProblem.RESEND_WAIT.takeIf { remaining > 0 })
                }
            }
        }
    }
    private fun perform(action: suspend () -> Unit) {
        if (state.value.submitting) return
        mutable.value = state.value.copy(submitting = true, problem = null, notice = null)
        val generation = ++requestGeneration
        job = (requestScope ?: viewModelScope).launch {
            try { action() }
            finally {
                if (generation == requestGeneration) mutable.value = state.value.copy(submitting = false)
            }
        }
    }
    override fun onCleared() {
        job?.cancel()
        cooldownJob?.cancel()
        super.onCleared()
    }
}
