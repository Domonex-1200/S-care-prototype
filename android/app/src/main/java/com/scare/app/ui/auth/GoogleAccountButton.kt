package com.scare.app.ui.auth

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.scare.app.BuildConfig
import com.scare.app.R
import com.scare.app.ui.theme.ScareError
import kotlinx.coroutines.launch

@Composable
internal fun GoogleAccountButton(
    enabled: Boolean,
    submit: (String) -> Unit,
    @StringRes label: Int = R.string.auth_google_signin
) {
    val clientId = BuildConfig.SCARE_GOOGLE_CLIENT_ID
    if (clientId.isBlank()) return
    val context = LocalContext.current
    val credentials = remember(context) { CredentialManager.create(context) }
    val scope = rememberCoroutineScope()
    var choosingAccount by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    OutlinedButton(onClick = {
        choosingAccount = true
        failed = false
        scope.launch {
            try {
                val option = GetSignInWithGoogleOption.Builder(clientId).build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val credential = credentials.getCredential(context, request).credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    submit(GoogleIdTokenCredential.createFrom(credential.data).idToken)
                } else {
                    failed = true
                }
            } catch (_: GetCredentialCancellationException) {
                // Closing the account chooser leaves the current screen intact.
            } catch (_: GetCredentialException) {
                failed = true
            } catch (_: GoogleIdTokenParsingException) {
                failed = true
            } finally {
                choosingAccount = false
            }
        }
    }, enabled = enabled && !choosingAccount,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("google_account_button")) {
        Text(stringResource(label))
    }
    if (failed) Text(stringResource(R.string.auth_google_error), color = ScareError)
}
