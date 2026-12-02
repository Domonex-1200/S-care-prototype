package com.scare.app.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

/** UI-only callback surface. Credentials are not saved across screen disposal or process recreation. */
@Composable
fun LoginScreen(onLoginClick: (email: String, password: String) -> Unit,
    onSignupClick: () -> Unit, modifier: Modifier = Modifier, submitting: Boolean = false,
    status: String? = null, connected: Boolean = false, onRecover: (() -> Unit)? = null,
    initialEmail: String? = null, initialAutomatic: Boolean = false,
    onRememberedLogin: ((String, String, Boolean, Boolean) -> Unit)? = null,
    googleSignIn: (@Composable () -> Unit)? = null) {
    val passwordFocus = remember { FocusRequester() }
    var email by remember(initialEmail) { mutableStateOf(initialEmail.orEmpty()) }
    var rememberEmail by remember(initialEmail) { mutableStateOf(initialEmail != null) }
    var automatic by remember(initialAutomatic) { mutableStateOf(initialAutomatic) }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    AuthFormLayout(modifier.testTag("auth_login"), footer = {
        ScarePrimaryButton(stringResource(R.string.auth_login), {
            if (onRememberedLogin != null) onRememberedLogin(email, password, rememberEmail, automatic)
            else onLoginClick(email, password)
        },
            Modifier.fillMaxWidth().testTag("auth_login_submit"), enabled = !submitting, loading = submitting)
        googleSignIn?.invoke()
        AuthLink(stringResource(R.string.auth_signup_link), "auth_signup_link", onSignupClick)
    }) {
        Text(stringResource(R.string.auth_login_eyebrow), color = ScarePrimary,
            style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
        Text(stringResource(R.string.auth_login_title), color = ScareText,
            style = ScareHeadingLarge.copy(fontSize = 27.sp, lineHeight = 37.8.sp))
        Text(stringResource(R.string.auth_login_subtitle), color = ScareTextMuted, style = ScareCaption)
        Surface(Modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
            Column(Modifier.heightIn(min = 122.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.auth_login_hero_eyebrow), color = ScarePrimary,
                    style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                Text(stringResource(R.string.auth_login_hero), color = ScareText,
                    style = ScareHeadingMedium.copy(fontSize = 18.sp, lineHeight = 25.2.sp))
            }
        }
        AuthTextField(stringResource(R.string.auth_email_label), stringResource(R.string.auth_email_placeholder),
            email, { email = it }, "auth_login_email", nextFocus = passwordFocus)
        AuthTextField(stringResource(R.string.auth_password_label), stringResource(R.string.auth_password_placeholder),
            password, { password = it }, "auth_login_password", password = true, visible = visible,
            onVisibilityChange = { visible = !visible }, last = true, focusRequester = passwordFocus)
        if (onRememberedLogin != null) {
            LoginOption("이메일 기억하기", rememberEmail, !submitting, "auth_remember_email") { rememberEmail = it }
            LoginOption("자동 로그인", automatic, !submitting, "auth_automatic_login") { automatic = it }
        }
        if (onRecover != null) {
            AuthLink("비밀번호 찾기", "auth_find_password", onRecover)
        }
        if (status != null) Text(status, color = ScarePrimary, modifier = Modifier.testTag("auth_status"))
        else if (!connected) AuthNotice(stringResource(R.string.auth_login_notice_title), stringResource(R.string.auth_login_notice))
    }
}

@Composable
private fun LoginOption(label: String, checked: Boolean, enabled: Boolean, tag: String,
    onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChecked),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label, color = ScareText, style = ScareBody)
    }
}
