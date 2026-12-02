package com.scare.app.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.scare.app.R
import com.scare.app.presentation.auth.AuthUiState
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

@Composable
internal fun CodeTimeLabel(seconds: Long, verified: Boolean, lifetime: Long, completion: String = "가입 완료까지") {
    val time = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    val validity = if (lifetime % 60 == 0L) "${lifetime / 60}분" else "${lifetime}초"
    Text(when {
        seconds == 0L -> "유효 시간이 끝났어요. 새 인증번호를 받아 주세요."
        verified -> "$completion $time"
        else -> "코드는 발급 후 ${validity}간 유효합니다. 남은 시간 $time"
    }, color = if (seconds == 0L) ScareError else ScarePrimary, style = ScareCaption,
        modifier = Modifier.testTag("auth_code_time"))
}

@Composable
internal fun PasswordRecoveryScreen(state: AuthUiState, status: String?, back: () -> Unit,
    changeEmail: (String) -> Unit, send: (String) -> Unit, verify: (String) -> Unit,
    reset: (String, String) -> Unit,
    modifier: Modifier = Modifier) {
    val email = state.signupEmail
    val verified = state.emailVerified && (state.codeRemainingSeconds ?: 0) > 0
    val canEditPassword = verified && !state.submitting
    var code by remember(email, state.codeGeneration) { mutableStateOf("") }
    var password by remember(email, verified) { mutableStateOf("") }
    var confirmation by remember(email, verified) { mutableStateOf("") }
    var showPassword by remember(verified) { mutableStateOf(false) }
    var showConfirmation by remember(verified) { mutableStateOf(false) }
    BackHandler(enabled = !state.submitting, onBack = back)
    AuthFormLayout(modifier.testTag("auth_recovery"), footer = {
        ScarePrimaryButton("새 비밀번호 저장", { reset(password, confirmation) },
            Modifier.fillMaxWidth().testTag("auth_recovery_submit"),
            enabled = canEditPassword && password.isNotEmpty() && confirmation.isNotEmpty())
        AuthLink("취소하고 로그인으로 돌아가기", "auth_recovery_back", back)
    }) {
        Text("비밀번호 찾기", color = ScareText, style = ScareHeadingLarge)
        Text("가입 이메일의 8자리 코드로 새 비밀번호를 설정해요.", color = ScareTextMuted)
        AuthTextField("가입 이메일", "you@example.com", email, changeEmail, "auth_recovery_email", enabled = !state.submitting)
        val cooldown = state.retryAfterSeconds
        val codeSent = state.codeRemainingSeconds != null
        ScarePrimaryButton(when {
            cooldown != null -> "다시 보내기 · ${cooldown}초"
            codeSent -> "재설정 코드 다시 보내기"
            else -> "재설정 코드 받기"
        }, { send(email) }, Modifier.fillMaxWidth().testTag("auth_recovery_send"),
            enabled = !state.submitting && cooldown == null)
        AuthTextField("재설정 코드", "숫자 8자리", code, { code = it.filter { digit -> digit in '0'..'9' }.take(8) },
            "auth_recovery_code", keyboardType = KeyboardType.Number, enabled = !state.submitting && !verified)
        ScarePrimaryButton(stringResource(R.string.auth_verify_code), { verify(code) },
            Modifier.fillMaxWidth().testTag("auth_recovery_verify"),
            enabled = !state.submitting && !verified && (state.codeRemainingSeconds ?: 0) > 0)
        if (status != null) Text(status, color = if (state.problem == null) ScarePrimary else ScareError,
            style = ScareCaption, modifier = Modifier.testTag("auth_status"))
        state.codeRemainingSeconds?.let { CodeTimeLabel(it, verified, state.codeLifetimeSeconds, "비밀번호 저장까지") }
        Text(stringResource(if (verified) R.string.password_change_policy else R.string.auth_recovery_locked),
            color = ScareTextMuted, style = ScareCaption)
        AuthTextField("새 비밀번호", "", password, { password = it }, "auth_recovery_password",
            password = true, visible = showPassword, onVisibilityChange = { showPassword = !showPassword }, enabled = canEditPassword)
        AuthTextField("새 비밀번호 확인", "", confirmation, { confirmation = it }, "auth_recovery_confirmation",
            password = true, visible = showConfirmation, onVisibilityChange = { showConfirmation = !showConfirmation },
            last = true, enabled = canEditPassword)
    }
}
