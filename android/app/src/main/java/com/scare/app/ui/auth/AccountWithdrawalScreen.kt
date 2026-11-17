package com.scare.app.ui.auth

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scare.app.R
import com.scare.app.data.repository.AccountWithdrawalResult
import com.scare.app.presentation.auth.*
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

@Composable
fun AccountWithdrawalRoute(viewModel: AccountWithdrawalViewModel) {
    val state by viewModel.state.collectAsState()
    val revision by viewModel.session.authContextRevision.collectAsState()
    if (!state.open || state.revision != revision) return
    Dialog(onDismissRequest = viewModel::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val busy = state.stage == AccountWithdrawalStage.SUBMITTING
        AuthFormLayout(Modifier.fillMaxSize().testTag("withdrawal_screen"), footer = {
            if (state.stage == AccountWithdrawalStage.INFO || busy) {
                ScarePrimaryButton(stringResource(R.string.withdrawal_proceed), viewModel::requestConfirmation,
                    Modifier.fillMaxWidth().testTag("withdrawal_proceed"), enabled = !busy, loading = busy)
            } else if (state.stage == AccountWithdrawalStage.RESULT) {
                ScarePrimaryButton(stringResource(R.string.withdrawal_local_action), viewModel::requestLocalExit,
                    Modifier.fillMaxWidth().testTag("withdrawal_local"))
            }
            ScarePrimaryButton(stringResource(R.string.withdrawal_cancel), viewModel::close,
                Modifier.fillMaxWidth().testTag("withdrawal_cancel"), enabled = !busy)
        }) {
            Text(stringResource(R.string.withdrawal_title), color = ScareText, style = ScareHeadingLarge)
            Text(stringResource(R.string.withdrawal_info), color = ScareText, style = ScareBody)
            Text(stringResource(R.string.withdrawal_retention), Modifier.testTag("withdrawal_retention"), color = ScareTextMuted, style = ScareBody)
            Text(stringResource(R.string.withdrawal_access_note), color = ScareTextMuted, style = ScareCaption)
            state.result?.let { result ->
                Text(stringResource(when(result) {
                    AccountWithdrawalResult.UNAUTHENTICATED -> R.string.withdrawal_auth_error
                    AccountWithdrawalResult.FORBIDDEN -> R.string.withdrawal_forbidden
                    AccountWithdrawalResult.ALREADY_WITHDRAWN -> R.string.withdrawal_already
                    AccountWithdrawalResult.SERVER_UNCERTAIN -> R.string.withdrawal_server_unknown
                    AccountWithdrawalResult.NETWORK_UNCERTAIN -> R.string.withdrawal_network_unknown
                    AccountWithdrawalResult.UNEXPECTED_UNCERTAIN, AccountWithdrawalResult.AUTH_CONTEXT_CHANGED -> R.string.withdrawal_unexpected_unknown
                    AccountWithdrawalResult.NOT_CONFIGURED -> R.string.auth_error_configuration
                    AccountWithdrawalResult.WITHDRAWN -> R.string.withdrawal_confirmed_waiting
                }), Modifier.testTag("withdrawal_status"), color = ScarePrimary, style = ScareBody)
            }
        }
        val local = state.stage == AccountWithdrawalStage.LOCAL_CONFIRMING
        if (local || state.stage == AccountWithdrawalStage.CONFIRMING) {
            AlertDialog(onDismissRequest = viewModel::cancelConfirmation, modifier = Modifier.testTag("withdrawal_confirmation"),
                containerColor = ScareSurface,
                title = { Text(stringResource(if(local) R.string.withdrawal_local_action else R.string.withdrawal_final_title), color = ScareText) },
                text = { Text(stringResource(if(local) R.string.withdrawal_local_warning else R.string.withdrawal_final_message), color = ScareText) },
                confirmButton = { TextButton(onClick = { if(local) viewModel.confirmLocalExit() else viewModel.confirm() },
                    modifier = Modifier.testTag("withdrawal_confirm")) { Text(stringResource(R.string.withdrawal_confirm), color = ScarePrimary) } },
                dismissButton = { TextButton(onClick = viewModel::cancelConfirmation, modifier = Modifier.testTag("withdrawal_confirm_cancel")) {
                    Text(stringResource(R.string.withdrawal_cancel), color = ScareText)
                } })
        }
    }
}
