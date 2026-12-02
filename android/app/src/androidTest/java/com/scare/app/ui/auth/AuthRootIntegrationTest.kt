package com.scare.app.ui.auth

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.data.remote.*
import com.scare.app.presentation.auth.*
import com.scare.app.presentation.navigation.AppNavigationViewModel
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.ui.ScareApp
import com.scare.app.ui.theme.ScareTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AuthRootIntegrationTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private fun owner(status: Int = 200) = AppIntegrationViewModel("https://example.test",
        AuthApiTransport { path, _ ->
            if (path.endsWith("login")) ApiResponse(status,
                if (status == 200) """{"accessToken":"test-T","refreshToken":"test-R","tokenType":"Bearer"}"""
                else """{"code":"AUTH_INVALID_CREDENTIALS"}""")
            else when (path) {
                "/api/v1/auth/email/verify-code" -> ApiResponse(200, """{"verificationTicket":"${"a".repeat(43)}"}""")
                "/api/v1/auth/signup" -> ApiResponse(201, "")
                else -> ApiResponse(204, "", resendCooldownSeconds = 30)
            }
        }, ApiTransport { _, _, _, _, _ -> error("no workout yet") })
    private fun show(owner: AppIntegrationViewModel): AuthViewModel {
        val auth = ViewModelProvider(store, owner.authFactory)[AuthViewModel::class.java]
        val navigation = ViewModelProvider(store, owner.exerciseFactory)[ExerciseNavigationViewModel::class.java]
        val appNavigation = AppNavigationViewModel()
        compose.setContent { ScareTheme { AuthRoot(auth) { ScareApp(appNavigation, navigation) } } }
        return auth
    }
    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
    private fun enter(tag: String, value: String) = compose.onNodeWithTag(tag).performScrollTo().performTextInput(value)
    @Test fun startsAtLoginAndActualSuccessfulLoginOpensHome() {
        val owner = owner()
        val vm = show(owner)
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithTag("home_content").assertDoesNotExist()
        enter("auth_login_email", "a@b.c"); enter("auth_login_password", "x")
        click("auth_login_submit")
        compose.waitUntil(5000) { owner.session.isAuthenticated.value }
        compose.onNodeWithTag("auth_login").assertDoesNotExist()
        compose.onNodeWithTag("home_content").assertExists()
        compose.runOnIdle {
            assertFalse(vm.state.value.toString().contains("test-T"))
            store.clear()
        }
    }
    @Test fun rejectedLoginKeepsAuthRoot() {
        val owner = owner(401)
        val vm = show(owner)
        enter("auth_login_email", "a@b.c"); enter("auth_login_password", "x"); click("auth_login_submit")
        compose.waitUntil(5000) { vm.state.value.problem != null }
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithText("이메일 또는 비밀번호가 올바르지 않습니다.").assertExists()
        compose.runOnIdle { assertFalse(owner.session.isAuthenticated.value); store.clear() }
    }
    @Test fun verificationSignupReturnsLoginAndClearsPasswordWithoutAuthenticating() {
        val owner = owner()
        val vm = show(owner)
        click("auth_signup_link")
        compose.onNodeWithTag("auth_verify_code").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("인증 번호 발송 후 인증 번호를 입력하십시오.").assertExists()
        enter("auth_signup_email", "a@b.c")
        click("auth_send_code")
        compose.waitUntil(5000) { vm.state.value.notice == AuthNotice.CODE_SENT }
        enter("auth_verification_code", "012345"); click("auth_verify_code")
        compose.waitUntil(5000) { vm.state.value.emailVerified }
        enter("auth_signup_password", "A1!bcd"); enter("auth_signup_confirm", "A1!bcd"); click("auth_signup_submit")
        compose.waitUntil(5000) { vm.state.value.notice == AuthNotice.SIGNUP_COMPLETE }
        compose.onNodeWithTag("auth_login").assertExists()
        assertEquals("", compose.onNodeWithTag("auth_login_password").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        compose.runOnIdle { assertFalse(owner.session.isAuthenticated.value); store.clear() }
    }

    @Test fun recoveryRequiresCodeConfirmationBeforePasswordFieldsUnlock() {
        val vm = show(owner())
        compose.onNodeWithTag("auth_find_id").assertDoesNotExist()
        click("auth_find_password")
        compose.onNodeWithTag("auth_recovery_password").performScrollTo().assertIsNotEnabled()
        enter("auth_recovery_email", "a@b.c")
        click("auth_recovery_send")
        compose.waitUntil(5_000) { vm.state.value.notice == AuthNotice.RECOVERY_REQUESTED }
        enter("auth_recovery_code", "12345678")
        compose.onNodeWithTag("auth_recovery_password").performScrollTo().assertIsNotEnabled()
        click("auth_recovery_verify")
        compose.waitUntil(5_000) { vm.state.value.emailVerified && !vm.state.value.submitting }
        compose.onNodeWithTag("auth_recovery_password").performScrollTo().assertIsEnabled()
        click("auth_recovery_back")
        compose.onNodeWithTag("auth_login").assertExists()
        compose.runOnIdle { assertFalse(vm.state.value.emailVerified); store.clear() }
    }
}
