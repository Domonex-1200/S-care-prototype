package com.scare.app.ui.my

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scare.app.data.remote.*
import com.scare.app.presentation.my.*
import com.scare.app.ui.theme.*
import com.scare.app.ui.components.*
import androidx.compose.ui.res.stringResource
import com.scare.app.R

/** Pure editor: profile data and user callbacks only; no network or session ownership. */
@Composable
internal fun ProfileEditScreen(profile: UserProfileResponse, edit: ProfileEditState,
    nickname: (String) -> Unit, gender: (ProfileGender?) -> Unit, height: (String) -> Unit,
    weight: (String) -> Unit, birth: (String) -> Unit, save: () -> Unit, cancel: () -> Unit,
    home: () -> Unit, exercises: () -> Unit, records: (() -> Unit)?, modifier: Modifier = Modifier,
    selectedTab: ScareBottomTab = ScareBottomTab.My) {
    BackHandler { if (!edit.saving) cancel() }
    Surface(modifier.fillMaxSize().testTag("my_profile_edit"), color = ScareBackground) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(20.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (edit.bodyOnly) R.string.my_body_title else R.string.profile_edit_title), color = ScareText, style = ScareHeadingMedium)
                Text(profile.email, Modifier.testTag("profile_edit_email"), color = ScareTextMuted)
                if (!edit.bodyOnly) EditField(stringResource(R.string.profile_edit_nickname), edit.draft.nickname, nickname, edit.saving, "nickname")
                Text(stringResource(R.string.profile_edit_gender), color = ScareText)
                if (profile.gender == null) {
                    FilterChip(edit.draft.gender == null, { gender(null) }, enabled = !edit.saving,
                        label = { Text(stringResource(R.string.profile_edit_gender_unset)) },
                        modifier = Modifier.testTag("profile_gender_keep"))
                }
                ProfileGender.entries.forEach { value ->
                    FilterChip(edit.draft.gender == value, { gender(value) }, enabled = !edit.saving,
                        label = { Text(when (value) { ProfileGender.MALE -> stringResource(R.string.profile_gender_male); ProfileGender.FEMALE -> stringResource(R.string.profile_gender_female); ProfileGender.NONE -> stringResource(R.string.profile_gender_none) }) },
                        modifier = Modifier.testTag("profile_gender_" + value.name))
                }
                EditField(stringResource(R.string.profile_edit_height), edit.draft.height, height, edit.saving, "height")
                EditField(stringResource(R.string.profile_edit_weight), edit.draft.weight, weight, edit.saving, "weight")
                OutlinedTextField(edit.draft.birthDate, birth, Modifier.fillMaxWidth().testTag("profile_edit_birth"),
                    enabled = !edit.saving, singleLine = true, label = { Text(stringResource(R.string.profile_edit_birth)) },
                    placeholder = { Text("20000101") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                Text(stringResource(R.string.profile_edit_no_delete), color = ScareTextMuted)
                edit.problem?.let {
                    Text(problemText(it), Modifier.testTag("profile_edit_error"), color = MaterialTheme.colorScheme.error)
                }
                if (edit.saving) CircularProgressIndicator(Modifier.testTag("profile_edit_saving"), color = ScarePrimary)
                ScarePrimaryButton(stringResource(R.string.profile_edit_save), save, Modifier.fillMaxWidth().testTag("profile_edit_save"), loading = edit.saving)
                TextButton(cancel, Modifier.fillMaxWidth().testTag("profile_edit_cancel"), enabled = !edit.saving) { Text(stringResource(R.string.profile_edit_cancel)) }
            }
            ScareBottomBar(selectedTab, onTabSelected = {
                when (it) {
                    ScareBottomTab.Home -> home()
                    ScareBottomTab.Exercise -> exercises()
                    ScareBottomTab.Records -> records?.invoke()
                    else -> Unit
                }
            }, enabledTabs = if (edit.saving) setOf(ScareBottomTab.My) else
                setOf(ScareBottomTab.Home, ScareBottomTab.Exercise, ScareBottomTab.My) +
                    (if (records != null) setOf(ScareBottomTab.Records) else emptySet()),
                modifier = Modifier.fillMaxWidth().testTag("my_bottom_bar"),
                windowInsets = WindowInsets(0, 0, 0, 0))

        }
    }
}
@Composable
private fun EditField(label: String, value: String, change: (String) -> Unit, saving: Boolean, tag: String) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag("profile_edit_" + tag),
        enabled = !saving, singleLine = true, label = { Text(label) },
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ScareText,
            unfocusedTextColor = ScareText, focusedBorderColor = ScarePrimary, cursorColor = ScarePrimary))
}
@Composable
private fun problemText(problem: ProfileEditProblem): String = when (problem) {
    ProfileEditProblem.NICKNAME_TOO_LONG -> stringResource(R.string.profile_edit_long_name)
    ProfileEditProblem.INVALID_HEIGHT -> stringResource(R.string.profile_edit_bad_height)
    ProfileEditProblem.INVALID_WEIGHT -> stringResource(R.string.profile_edit_bad_weight)
    ProfileEditProblem.INVALID_BIRTH_DATE -> stringResource(R.string.profile_edit_bad_birth)
    ProfileEditProblem.CANNOT_CLEAR -> stringResource(R.string.profile_edit_cannot_clear)
    ProfileEditProblem.UNAUTHENTICATED -> stringResource(R.string.profile_edit_auth)
    ProfileEditProblem.FORBIDDEN -> stringResource(R.string.profile_edit_forbidden)
    ProfileEditProblem.VALIDATION_REJECTED -> stringResource(R.string.profile_edit_rejected)
    ProfileEditProblem.NETWORK -> stringResource(R.string.profile_edit_network)
    else -> stringResource(R.string.profile_edit_failed)
}
