package com.scare.app.ui.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.data.repository.AuthProblem
import com.scare.app.presentation.auth.*

@Composable
fun AuthRoot(viewModel: AuthViewModel, modifier: Modifier = Modifier,
    authenticatedContent: @Composable () -> Unit) {
    val authenticated by viewModel.session.isAuthenticated.collectAsState()
    val state by viewModel.state.collectAsState()
    if (authenticated) {
        authenticatedContent()
        return
    }
    val message = if (state.problem == AuthProblem.RESEND_WAIT && state.retryAfterSeconds != null)
        stringResource(R.string.auth_error_wait_seconds, state.retryAfterSeconds!!) else state.problem?.let {
        stringResource(when (it) {
            AuthProblem.RESEND_WAIT -> R.string.auth_error_wait
            AuthProblem.CODE_LOCKED -> R.string.auth_error_locked
            AuthProblem.VALIDATION -> R.string.auth_error_validation
            AuthProblem.INVALID_CREDENTIALS -> R.string.auth_error_credentials
            AuthProblem.NOT_VERIFIED -> R.string.auth_error_not_verified
            AuthProblem.INVALID_CODE -> R.string.auth_error_code
            AuthProblem.EXPIRED_CODE -> R.string.auth_error_expired
            AuthProblem.ALREADY_EXISTS -> R.string.auth_error_exists
            AuthProblem.USER_WITHDRAWN -> R.string.auth_error_withdrawn
            AuthProblem.UNAVAILABLE -> R.string.auth_error_network
            AuthProblem.SERVER_ERROR -> R.string.auth_error_server
            AuthProblem.INVALID_RESPONSE -> R.string.auth_error_response
            AuthProblem.NOT_CONFIGURED -> R.string.auth_error_configuration
        })
    } ?: state.notice?.let {
        stringResource(when (it) {
            AuthNotice.CODE_SENT -> R.string.auth_code_sent
            AuthNotice.VERIFIED -> R.string.auth_code_verified
            AuthNotice.SIGNUP_COMPLETE -> R.string.auth_signup_complete
            AuthNotice.LOCAL_LOGOUT -> R.string.logout_local_notice
            AuthNotice.PASSWORD_CHANGED -> R.string.password_changed_notice
            AuthNotice.ACCOUNT_WITHDRAWN -> R.string.withdrawal_completed
            AuthNotice.WITHDRAWAL_UNCONFIRMED -> R.string.withdrawal_local_notice
        })
    }
    val login = { viewModel.navigate(AuthDestination.LOGIN) }
    if (state.destination == AuthDestination.LOGIN) {
        LoginScreen(viewModel::login, { viewModel.navigate(AuthDestination.SIGNUP) },
            modifier, state.submitting, message, connected = true)
    } else {
        SignupScreen(viewModel::signup, login, login, modifier, state.submitting, message,
            viewModel::emailChanged, viewModel::sendCode, viewModel::verifyCode, initialEmail = state.signupEmail,
            resendWaiting = state.problem == AuthProblem.RESEND_WAIT && (state.retryAfterSeconds ?: 0) > 0)
    }
}
