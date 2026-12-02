package com.scare.app.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

/** Confirmation is local presentation data, not a Backend request contract. No success is synthesized. */
@Composable
fun SignupScreen(onSignupClick: (email: String, password: String, passwordConfirm: String) -> Unit,
    onLoginClick: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier,
    submitting: Boolean = false, status: String? = null,
    onEmailChanged: (String) -> Unit = {},
    onSendCode: ((String) -> Unit)? = null,
    onVerifyCode: ((String, String) -> Unit)? = null, initialEmail: String = "", resendWaiting: Boolean = false,
    resendSeconds: Long? = null, remainingSeconds: Long? = null, lifetimeSeconds: Long = 300,
    codeGeneration: Long = 0, verified: Boolean = false, verificationStatus: Boolean = false,
    verificationError: Boolean = false) {
    val passwordFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    var email by remember { mutableStateOf(initialEmail) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var code by remember(codeGeneration) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var confirmVisible by remember { mutableStateOf(false) }
    val backLabel = stringResource(R.string.auth_back_login)
    BackHandler(onBack = onBack)
    AuthFormLayout(modifier.testTag("auth_signup"), footer = {
        ScarePrimaryButton(stringResource(R.string.auth_signup), { onSignupClick(email, password, confirm) },
            Modifier.fillMaxWidth().testTag("auth_signup_submit"), enabled = !submitting, loading = submitting)
        AuthLink(stringResource(R.string.auth_login_link), "auth_login_link", onLoginClick)
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .testTag("auth_signup_back").semantics { contentDescription = backLabel },
                contentPadding = PaddingValues(0.dp)) { Text("←", color = ScareText, fontSize = 23.sp) }
            Text(stringResource(R.string.auth_signup), color = ScareText,
                style = ScareHeadingMedium.copy(fontSize = 22.sp, lineHeight = 30.8.sp))
        }
        Text(stringResource(R.string.auth_signup_subtitle), color = ScareTextMuted, style = ScareCaption)
        AuthTextField(stringResource(R.string.auth_email_label), stringResource(R.string.auth_email_placeholder),
            email, { email = it; code = ""; onEmailChanged(it) }, "auth_signup_email", nextFocus = passwordFocus)
        if (onSendCode != null && onVerifyCode != null) {
            ScarePrimaryButton(when {
                resendSeconds != null -> "다시 보내기 · ${resendSeconds}초"
                codeGeneration > 0 -> "인증번호 다시 보내기"
                else -> stringResource(R.string.auth_send_code)
            }, { onSendCode(email) },
                Modifier.fillMaxWidth().testTag("auth_send_code"), enabled = !submitting && !resendWaiting)
            AuthTextField(stringResource(R.string.auth_code_label), "012345", code, { code = it.filter { digit -> digit in '0'..'9' }.take(6) },
                "auth_verification_code", keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
            ScarePrimaryButton(stringResource(R.string.auth_verify_code), { onVerifyCode(email, code) },
                Modifier.fillMaxWidth().testTag("auth_verify_code"), enabled = !submitting && (remainingSeconds ?: 0) > 0 && !verified)
            if (status != null && verificationStatus) Text(status, color = if (verificationError) ScareError else ScarePrimary,
                modifier = Modifier.testTag("auth_status"))
            else if (remainingSeconds == null) Text(stringResource(R.string.auth_code_required), color = ScareTextMuted, style = ScareCaption)
            if (remainingSeconds != null) CodeTimeLabel(remainingSeconds, verified, lifetimeSeconds)
        }
        AuthTextField(stringResource(R.string.auth_password_label), stringResource(R.string.auth_password_placeholder),
            password, { password = it }, "auth_signup_password", password = true, visible = visible,
            onVisibilityChange = { visible = !visible }, focusRequester = passwordFocus, nextFocus = confirmFocus)
        Text(stringResource(R.string.auth_signup_password_rules), color = ScareTextMuted, style = ScareCaption)
        AuthTextField(stringResource(R.string.auth_confirm_label), stringResource(R.string.auth_confirm_placeholder),
            confirm, { confirm = it }, "auth_signup_confirm", password = true, visible = confirmVisible,
            onVisibilityChange = { confirmVisible = !confirmVisible }, last = true, focusRequester = confirmFocus)
        if (status != null && !verificationStatus) Text(status, color = ScarePrimary, modifier = Modifier.testTag("auth_status"))
        else if (onSendCode == null) AuthNotice(stringResource(R.string.auth_signup_notice_title), stringResource(R.string.auth_signup_notice))
        if (onSendCode == null) Text(stringResource(R.string.auth_signup_completion_note), color = ScareTextMuted,
            style = ScareCaption.copy(fontSize = 11.sp))
    }
}
