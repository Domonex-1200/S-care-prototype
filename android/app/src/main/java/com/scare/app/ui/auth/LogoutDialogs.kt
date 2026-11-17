package com.scare.app.ui.auth

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.presentation.auth.LogoutStage
import com.scare.app.presentation.auth.LogoutViewModel
import com.scare.app.ui.theme.*

@Composable
fun LogoutDialogs(viewModel: LogoutViewModel) {
    val state by viewModel.state.collectAsState()
    val revision by viewModel.session.authContextRevision.collectAsState()
    if (state.authRevision != revision || state.stage == LogoutStage.NONE) return
    val busy = state.stage == LogoutStage.SUBMITTING
    val local = state.stage == LogoutStage.LOCAL_CONFIRMING
    val failed = state.stage == LogoutStage.FAILED
    val blocked = state.stage == LogoutStage.BLOCKED
    AlertDialog(onDismissRequest = { if (!busy) { if (local) viewModel.cancelLocalLogout() else viewModel.cancel() } },
        modifier = Modifier.testTag("logout_dialog"), containerColor = ScareSurface,
        title = { Text(stringResource(R.string.my_logout), color = ScareText) },
        text = {
            if (busy) CircularProgressIndicator(color = ScarePrimary, modifier = Modifier.testTag("logout_loading"))
            else Text(stringResource(when {
                blocked -> R.string.logout_blocked
                local -> R.string.logout_local_warning
                failed -> R.string.logout_failed
                else -> R.string.logout_confirm_message
            }), color = ScareText)
        },
        confirmButton = {
            if (!busy) TextButton(onClick = {
                when { blocked -> viewModel.cancel(); local -> viewModel.confirmLocalLogout(); else -> viewModel.confirm() }
            }, modifier = Modifier.testTag("logout_confirm")) {
                Text(stringResource(when { blocked -> R.string.logout_close; local -> R.string.logout_local_confirm
                    failed -> R.string.logout_retry; else -> R.string.my_logout }), color = ScarePrimary)
            }
        },
        dismissButton = {
            if (!busy && !blocked) {
                TextButton(onClick = { if (local) viewModel.cancelLocalLogout() else viewModel.cancel() },
                    modifier = Modifier.testTag("logout_cancel")) { Text(stringResource(R.string.logout_cancel), color = ScareText) }
                if (failed) TextButton(onClick = viewModel::requestLocalLogout, modifier = Modifier.testTag("logout_local")) {
                    Text(stringResource(R.string.logout_local), color = ScarePrimary)
                }
            }
        })
}
