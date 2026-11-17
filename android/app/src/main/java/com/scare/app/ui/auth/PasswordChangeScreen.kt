package com.scare.app.ui.auth

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scare.app.R
import com.scare.app.data.repository.PasswordChangeResult
import com.scare.app.presentation.auth.*
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

@Composable
fun PasswordChangeRoute(viewModel: PasswordChangeViewModel) {
    val state by viewModel.state.collectAsState()
    val revision by viewModel.session.authContextRevision.collectAsState()
    if (!state.open || state.revision != revision) return
    Dialog(onDismissRequest = viewModel::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PasswordChangeScreen(state, viewModel::submit, viewModel::close)
    }
}

@Composable
internal fun PasswordChangeScreen(state: PasswordChangeUiState, submit: (String, String, String) -> Unit, close: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var showCurrent by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showConfirmation by remember { mutableStateOf(false) }
    val unknown = state.result == PasswordChangeResult.OUTCOME_UNKNOWN
    AuthFormLayout(Modifier.fillMaxSize().testTag("password_change_screen"), footer = {
        ScarePrimaryButton(stringResource(R.string.password_change_submit), { submit(current,replacement,confirmation) },
            Modifier.fillMaxWidth().testTag("password_change_submit"), enabled = !state.submitting && !unknown, loading = state.submitting)
        ScarePrimaryButton(stringResource(R.string.password_change_cancel), close,
            Modifier.fillMaxWidth().testTag("password_change_cancel"), enabled = !state.submitting)
    }) {
        Text(stringResource(R.string.password_change_title), color = ScareText, style = ScareHeadingLarge)
        Text(stringResource(R.string.password_change_policy), color = ScareTextMuted, style = ScareCaption)
        AuthTextField(stringResource(R.string.password_current), "", current,
            { if (!state.submitting && !unknown) current=it }, "password_current", password=true,
            visible=showCurrent, onVisibilityChange={ showCurrent=!showCurrent })
        AuthTextField(stringResource(R.string.password_new), "", replacement,
            { if (!state.submitting && !unknown) replacement=it }, "password_new", password=true,
            visible=showNew, onVisibilityChange={ showNew=!showNew })
        AuthTextField(stringResource(R.string.password_confirmation), "", confirmation,
            { if (!state.submitting && !unknown) confirmation=it }, "password_confirmation", password=true,
            visible=showConfirmation, onVisibilityChange={ showConfirmation=!showConfirmation }, last=true)
        val message = state.inputProblem?.let { when(it) {
            PasswordInputProblem.REQUIRED -> R.string.password_required
            PasswordInputProblem.CONFIRMATION -> R.string.password_confirmation_error
            PasswordInputProblem.SAME -> R.string.password_same
            PasswordInputProblem.POLICY -> R.string.password_change_policy
            PasswordInputProblem.BLOCKED -> R.string.logout_blocked
        } } ?: state.result?.let { when(it) {
            PasswordChangeResult.CURRENT_MISMATCH -> R.string.password_current_error
            PasswordChangeResult.UNCHANGED -> R.string.password_same
            PasswordChangeResult.VALIDATION -> R.string.password_change_policy
            PasswordChangeResult.UNAUTHENTICATED, PasswordChangeResult.AUTH_CONTEXT_CHANGED -> R.string.password_auth_error
            PasswordChangeResult.FORBIDDEN -> R.string.password_forbidden
            PasswordChangeResult.OUTCOME_UNKNOWN -> R.string.password_unknown
            PasswordChangeResult.NOT_CONFIGURED -> R.string.auth_error_configuration
            PasswordChangeResult.CHANGED -> R.string.password_changed_notice
        } }
        if (message != null) Text(stringResource(message), Modifier.testTag("password_change_status"), color=ScarePrimary, style=ScareBody)
    }
}
