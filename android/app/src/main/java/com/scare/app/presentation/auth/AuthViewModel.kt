package com.scare.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.auth.SavedLogin
import com.scare.app.data.repository.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

enum class AuthDestination { LOGIN, SIGNUP, RECOVERY }
data class LoginOptions(val email: String? = null, val automatic: Boolean = false)
enum class AuthNotice { CODE_SENT, CODE_RESENT, RECOVERY_REQUESTED, PASSWORD_RESET, VERIFIED, SIGNUP_COMPLETE, LOCAL_LOGOUT, PASSWORD_CHANGED, ACCOUNT_WITHDRAWN, WITHDRAWAL_UNCONFIRMED }
data class AuthUiState(
    val destination: AuthDestination = AuthDestination.LOGIN,
    val submitting: Boolean = false,
    val emailVerified: Boolean = false,
    val signupEmail: String = "",
    val problem: AuthProblem? = null,
    val notice: AuthNotice? = null,
    val retryAfterSeconds: Long? = null,
    val codeRemainingSeconds: Long? = null,
    val codeLifetimeSeconds: Long = 300,
    val codeGeneration: Long = 0
)

/** Owns request ordering, not credentials. Optional scope is a deterministic unit-test seam. */
class AuthViewModel(private val repository: AuthRepository, val session: InMemoryAuthSession,
    private val requestScope: CoroutineScope? = null,
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000L }) : ViewModel() {
    private val mutable = MutableStateFlow(AuthUiState())
    val state = mutable.asStateFlow()
    private val savedOptions = MutableStateFlow(LoginOptions())
    val loginOptions = savedOptions.asStateFlow()
    private var restorationStarted = false
    private var email = ""
    private var emailRevision = 0L
    private var verifiedEmail: String? = null
    private var verifiedRecoveryCode: String? = null
    private var job: Job? = null
    private var cooldownJob: Job? = null
    private data class Deadlines(val expiry: Long?, val resend: Long, val lifetime: Long, val generation: Long)
    private val deadlines = linkedMapOf<Pair<AuthDestination, String>, Deadlines>()
    private var codeGeneration = 0L
    private fun timerKey() = state.value.destination to email.trim().lowercase()
    private var requestGeneration = 0L
    fun navigate(destination: AuthDestination) {
        if (state.value.submitting) return
        email = ""
        emailRevision++
        verifiedEmail = null
        verifiedRecoveryCode = null
        mutable.value = AuthUiState(destination)
        refreshTimers()
    }
    fun emailChanged(value: String) {
        if (email == value) return
        email = value
        emailRevision++
        verifiedEmail = null
        verifiedRecoveryCode = null
        mutable.value = state.value.copy(signupEmail = value, emailVerified = false, notice = null, problem = null)
        refreshTimers()
    }
    fun sendCode(value: String) {
        emailChanged(value)
        if (!validEmail(value)) { problem(AuthProblem.INVALID_EMAIL); return }
        refreshTimers()
        if (state.value.submitting || (state.value.retryAfterSeconds ?: 0) > 0) return
        verifiedEmail = null
        mutable.value = state.value.copy(emailVerified = false)
        val revision = emailRevision
        perform { when (val result = repository.sendVerificationCode(value)) {
            is AuthResult.Failure -> if (revision == emailRevision) problem(result.problem, result.retryAfterSeconds)
            is AuthResult.Success -> if (revision == emailRevision) {
                val resent = deadlines[timerKey()]?.expiry != null
                verifiedEmail = null
                setDeadlines(result.value)
                mutable.value = state.value.copy(emailVerified = false,
                    notice = if (resent) AuthNotice.CODE_RESENT else AuthNotice.CODE_SENT)
            }
        } }
    }
    fun verifyCode(value: String, code: String) {
        emailChanged(value)
        refreshTimers()
        if (code.isBlank() || state.value.codeRemainingSeconds == null) { problem(AuthProblem.CODE_REQUIRED); return }
        if (state.value.codeRemainingSeconds == 0L) { problem(AuthProblem.EXPIRED_CODE); return }
        if (!validEmail(value)) { problem(AuthProblem.INVALID_EMAIL); return }
        if (!code.matches(Regex("[0-9]{6}"))) { problem(AuthProblem.INVALID_CODE); return }
        val revision = emailRevision
        perform { when (val result = repository.verifyCode(value, code)) {
            is AuthResult.Failure -> if (revision == emailRevision) problem(result.problem, result.retryAfterSeconds)
            is AuthResult.Success -> if (revision == emailRevision) {
                verifiedEmail = value
                mutable.value = state.value.copy(emailVerified = true, notice = AuthNotice.VERIFIED)
            }
        } }
    }
    fun sendRecoveryCode(value: String) {
        emailChanged(value)
        if (!validEmail(value)) { problem(AuthProblem.INVALID_EMAIL); return }
        refreshTimers()
        if (state.value.submitting || (state.value.retryAfterSeconds ?: 0) > 0) return
        verifiedRecoveryCode = null
        mutable.value = state.value.copy(emailVerified = false)
        val revision = emailRevision
        perform {
            when (val result = repository.sendRecoveryCode(value)) {
                is AuthResult.Failure -> if (revision == emailRevision) problem(result.problem, result.retryAfterSeconds)
                is AuthResult.Success -> if (revision == emailRevision) {
                    setDeadlines(result.value)
                    mutable.value = state.value.copy(emailVerified = false, notice = AuthNotice.RECOVERY_REQUESTED)
                }
            }
        }
    }

    fun verifyRecoveryCode(code: String) {
        if (state.value.destination != AuthDestination.RECOVERY) return
        refreshTimers()
        if (code.isBlank() || state.value.codeRemainingSeconds == null) { problem(AuthProblem.CODE_REQUIRED); return }
        if (state.value.codeRemainingSeconds == 0L) { problem(AuthProblem.EXPIRED_CODE); return }
        if (!code.matches(Regex("[0-9]{8}"))) { problem(AuthProblem.INVALID_CODE); return }
        val address = email
        val revision = emailRevision
        perform {
            val result = repository.verifyRecoveryCode(address, code)
            if (revision != emailRevision) return@perform
            refreshTimers()
            when (result) {
                is AuthResult.Failure -> problem(result.problem, result.retryAfterSeconds)
                is AuthResult.Success -> if ((state.value.codeRemainingSeconds ?: 0) > 0) {
                    verifiedRecoveryCode = code
                    mutable.value = state.value.copy(emailVerified = true, notice = AuthNotice.VERIFIED)
                } else problem(AuthProblem.EXPIRED_CODE)
            }
        }
    }

    fun resetPassword(password: String, confirmation: String) {
        if (state.value.destination != AuthDestination.RECOVERY) return
        refreshTimers()
        val code = verifiedRecoveryCode ?: run { problem(AuthProblem.NOT_VERIFIED); return }
        if (password != confirmation || !validNewPassword(password)) { problem(AuthProblem.VALIDATION); return }
        val address = email
        val revision = emailRevision
        perform {
            val result = repository.resetPassword(address, code, password)
            if (revision != emailRevision) return@perform
            when (result) {
                is AuthResult.Failure -> {
                    if (result.problem in setOf(AuthProblem.INVALID_CODE, AuthProblem.EXPIRED_CODE, AuthProblem.CODE_LOCKED)) {
                        verifiedRecoveryCode = null
                        mutable.value = state.value.copy(emailVerified = false)
                    }
                    problem(result.problem, result.retryAfterSeconds)
                }
                is AuthResult.Success -> {
                    deadlines.remove(timerKey())
                    session.clearSavedSession()
                    resetAfterLogout(false)
                    mutable.value = state.value.copy(notice = AuthNotice.PASSWORD_RESET)
                }
            }
        }
    }

    private fun validEmail(value: String) = value.length <= 255 &&
        value.trim().matches(Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))

    private val signupPasswordPattern = Regex("^(?=.*[A-Z])(?=.*[0-9])(?=.*[^a-zA-Z0-9])[!-~]{6,72}$")

    private fun validNewPassword(value: String) = value.length in 8..20 && value.all { it in '!'..'~' } &&
        value.any { it in 'a'..'z' } && value.any { it in 'A'..'Z' } && value.any { it.isDigit() } &&
        value.any { !it.isLetterOrDigit() }

    fun signup(value: String, password: String, confirmation: String) {
        if (state.value.submitting) return
        if (value.isBlank() || password != confirmation) {
            problem(AuthProblem.VALIDATION); return
        }
        if (!signupPasswordPattern.matches(password)) {
            problem(AuthProblem.SIGNUP_PASSWORD); return
        }
        if (verifiedEmail != value) { problem(AuthProblem.NOT_VERIFIED); return }
        refreshTimers()
        if (state.value.codeRemainingSeconds == 0L) { problem(AuthProblem.EXPIRED_CODE); return }
        perform { when (val result = repository.signup(value, password)) {
            is AuthResult.Failure -> problem(result.problem, result.retryAfterSeconds)
            is AuthResult.Success -> {
                verifiedEmail = null
                email = ""
                emailRevision++
                mutable.value = AuthUiState(notice = AuthNotice.SIGNUP_COMPLETE, submitting = true)
                refreshTimers()
            }
        } }
    }
    fun restoreLogin() {
        if (restorationStarted || session.isAuthenticated.value || state.value.submitting) return
        restorationStarted = true
        val revision = session.authContextRevision.value
        perform {
            val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { session.readSavedLogin() }
            savedOptions.value = LoginOptions(saved.email, saved.refreshToken != null)
            val token = saved.refreshToken ?: return@perform
            val result = repository.reissue(token)
            if (revision != session.authContextRevision.value) return@perform
            when (result) {
                is AuthResult.Success -> session.activate(result.value, SavedLogin(saved.email, result.value.refreshToken))
                is AuthResult.Failure -> {
                    if (result.problem in setOf(AuthProblem.INVALID_CREDENTIALS, AuthProblem.VALIDATION, AuthProblem.USER_WITHDRAWN)) {
                        session.clearSavedSession()
                        savedOptions.value = LoginOptions(saved.email)
                    } else problem(result.problem)
                }
            }
        }
    }

    fun googleLogin(idToken: String) {
        val revision = session.authContextRevision.value
        perform {
            val result = repository.googleLogin(idToken)
            if (revision != session.authContextRevision.value) return@perform
            when (result) {
                is AuthResult.Failure -> problem(result.problem)
                is AuthResult.Success -> {
                    session.activate(result.value, SavedLogin(savedOptions.value.email, null))
                    showSignedOutOptions()
                }
            }
        }
    }

    fun login(value: String, password: String, rememberEmail: Boolean = false, automatic: Boolean = false) {
        val revision = session.authContextRevision.value
        perform {
            val result = repository.login(value, password, automatic)
            if (revision != session.authContextRevision.value) return@perform
            when (result) {
                is AuthResult.Failure -> problem(result.problem, result.retryAfterSeconds)
                is AuthResult.Success -> {
                    session.activate(result.value, SavedLogin(value.trim().takeIf { rememberEmail },
                        result.value.refreshToken.takeIf { automatic }))
                    savedOptions.value = LoginOptions(value.trim().takeIf { rememberEmail }, automatic)
                }
            }
        }
    }
    fun resetAfterLogout(localOnly: Boolean) {
        requestGeneration++
        job?.cancel()
        cooldownJob?.cancel()
        email = ""
        emailRevision++
        verifiedEmail = null
        verifiedRecoveryCode = null
        savedOptions.value = LoginOptions(savedOptions.value.email)
        mutable.value = AuthUiState(notice = if (localOnly) AuthNotice.LOCAL_LOGOUT else null)
    }
    fun showSignedOutOptions() { savedOptions.value = LoginOptions(savedOptions.value.email) }
    fun passwordChanged() {
        resetAfterLogout(false)
        mutable.value = state.value.copy(notice = AuthNotice.PASSWORD_CHANGED)
    }
    fun accountWithdrawalEnded(serverConfirmed: Boolean) {
        session.clearSavedSession(forgetEmail = true)
        savedOptions.value = LoginOptions()
        resetAfterLogout(false)
        mutable.value = state.value.copy(notice = if (serverConfirmed) AuthNotice.ACCOUNT_WITHDRAWN else AuthNotice.WITHDRAWAL_UNCONFIRMED)
    }
    private fun problem(value: AuthProblem, retryAfterSeconds: Long? = null) {
        mutable.value = state.value.copy(problem = value, notice = null, retryAfterSeconds = retryAfterSeconds)
        if (value == AuthProblem.RESEND_WAIT && retryAfterSeconds != null) {
            val existing = deadlines[timerKey()]
            rememberDeadline(timerKey(), Deadlines(existing?.expiry, elapsedMs() + retryAfterSeconds.coerceAtMost(86400) * 1000,
                existing?.lifetime ?: 300, existing?.generation ?: 0))
        }
        refreshTimers()
    }
    private fun setDeadlines(timing: VerificationTiming) {
        val now = elapsedMs()
        rememberDeadline(timerKey(), Deadlines(now + timing.lifetimeSeconds * 1000,
            now + timing.cooldownSeconds * 1000, timing.lifetimeSeconds, ++codeGeneration))
        refreshTimers()
    }
    private fun rememberDeadline(key: Pair<AuthDestination, String>, value: Deadlines) {
        deadlines.remove(key)
        deadlines[key] = value
        if (deadlines.size > 32) deadlines.remove(deadlines.keys.first())
    }
    private fun refreshTimers() {
        cooldownJob?.cancel()
        fun publish(): Boolean {
            val timer = deadlines[timerKey()]
            val now = elapsedMs()
            fun remaining(deadline: Long) = ((deadline - now).coerceAtLeast(0) + 999) / 1000
            val resend = timer?.let { remaining(it.resend) }?.takeIf { it > 0 }
            val expiry = timer?.expiry?.let(::remaining)
            if (expiry == 0L) verifiedRecoveryCode = null
            mutable.value = state.value.copy(retryAfterSeconds = resend, codeRemainingSeconds = expiry,
                codeLifetimeSeconds = timer?.lifetime ?: 300, codeGeneration = timer?.generation ?: 0,
                emailVerified = state.value.emailVerified && expiry != 0L,
                problem = state.value.problem.takeUnless { it == AuthProblem.RESEND_WAIT && resend == null })
            return resend != null || (expiry ?: 0) > 0
        }
        if (publish()) cooldownJob = (requestScope ?: viewModelScope).launch {
            do { delay(250) } while (publish())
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
