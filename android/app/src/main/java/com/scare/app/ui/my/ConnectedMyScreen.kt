package com.scare.app.ui.my

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.presentation.my.*
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

@Composable
fun ConnectedMyScreen(viewModel: MyProfileViewModel, onHome: () -> Unit, onExercises: () -> Unit,
    modifier: Modifier = Modifier, onOpenRecords: (() -> Unit)? = null, onLogout: (() -> Unit)? = null, onChangePassword: (() -> Unit)? = null, onWithdraw: (() -> Unit)? = null) {
    val state by viewModel.state.collectAsState()
    var panel by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val revision by viewModel.authRevision.collectAsState()
    DisposableEffect(viewModel) {
        viewModel.enter()
        onDispose { viewModel.leave() }
    }
    // Guard independently of collector scheduling: never render a profile from a previous context.
    val visible = if (state.authRevision == revision) state else MyProfileUiState(authRevision = revision)
    val profile = visible.profile
    val edit = visible.edit
    if (panel != null) {
        WorkoutSettingsScreen(goals = panel == "goals", onBack = { panel = null }, modifier = modifier)
        return
    }
    if (profile != null && edit != null) {
        ProfileEditScreen(profile, edit, viewModel::changeNickname, viewModel::changeGender,
            viewModel::changeHeight, viewModel::changeWeight, viewModel::changeBirthDate,
            viewModel::saveEdit, viewModel::cancelEdit, onHome, onExercises, onOpenRecords, modifier)
        return
    }
    MyScreen(onHome, onExercises, modifier, onOpenRecords, profileContent = {
        MyProfileContent(visible, viewModel::refresh)
    }, onEditProfile = if (visible.status == MyProfileStatus.CONTENT) viewModel::beginEdit else null, onLogout = onLogout, onChangePassword = onChangePassword, onWithdraw = onWithdraw,
        onBody = if (visible.status == MyProfileStatus.CONTENT) viewModel::beginBodyEdit else null,
        onGoals = { panel = "goals" }, onSettings = { panel = "settings" })
}

@Composable
private fun MyProfileContent(state: MyProfileUiState, retry: () -> Unit) {
    when (state.status) {
        MyProfileStatus.LOADING -> {
            CircularProgressIndicator(Modifier.testTag("my_profile_loading"), color = ScarePrimary)
            Text(stringResource(R.string.my_profile_loading), color = ScareTextMuted, style = ScareCaption)
        }
        MyProfileStatus.CONTENT -> {
            val profile = state.profile ?: return
            val missing = stringResource(R.string.my_profile_missing)
            Text(profile.nickname?.takeIf { it.isNotBlank() } ?: stringResource(R.string.my_profile_nickname_missing),
                Modifier.testTag("my_profile_nickname"), color = ScareText, style = ScareHeadingMedium)
            Text(profile.email, Modifier.testTag("my_profile_email"), color = ScarePrimary, style = ScareBody)
            Text(stringResource(R.string.my_profile_height, profile.height?.let { it.toString() + " cm" } ?: missing),
                color = ScareTextMuted, style = ScareCaption)
            Text(stringResource(R.string.my_profile_weight, profile.weight?.let { it.toString() + " kg" } ?: missing),
                color = ScareTextMuted, style = ScareCaption)
            Text(stringResource(R.string.my_profile_birth_date, profile.birthDate?.toString() ?: missing),
                color = ScareTextMuted, style = ScareCaption)
            TextButton(retry, Modifier.testTag("my_profile_refresh")) {
                Text(stringResource(R.string.my_profile_refresh), color = ScarePrimary)
            }
        }
        else -> {
            Text(stringResource(if (state.status == MyProfileStatus.UNAUTHENTICATED)
                R.string.my_profile_auth_required else R.string.my_profile_error),
                Modifier.testTag(if (state.status == MyProfileStatus.UNAUTHENTICATED)
                    "my_profile_unauthenticated" else "my_profile_error"),
                color = ScareTextMuted, style = ScareCaption)
            ScarePrimaryButton(stringResource(R.string.my_profile_retry), retry,
                Modifier.fillMaxWidth().testTag("my_profile_retry"))
        }
    }
}
