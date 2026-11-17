package com.scare.app.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    status: String? = null, connected: Boolean = false) {
    val passwordFocus = remember { FocusRequester() }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    AuthFormLayout(modifier.testTag("auth_login"), footer = {
        ScarePrimaryButton(stringResource(R.string.auth_login), { onLoginClick(email, password) },
            Modifier.fillMaxWidth().testTag("auth_login_submit"), enabled = !submitting, loading = submitting)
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
        if (status != null) Text(status, color = ScarePrimary, modifier = Modifier.testTag("auth_status"))
        else if (!connected) AuthNotice(stringResource(R.string.auth_login_notice_title), stringResource(R.string.auth_login_notice))
    }
}
