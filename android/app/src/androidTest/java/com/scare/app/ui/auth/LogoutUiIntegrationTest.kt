package com.scare.app.ui.auth

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.*
import com.scare.app.data.repository.AuthRepository
import com.scare.app.presentation.auth.*
import com.scare.app.presentation.navigation.*
import com.scare.app.ui.ScareApp
import com.scare.app.ui.theme.ScareTheme
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LogoutUiIntegrationTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private val session = InMemoryAuthSession()
    private val navigation = ExerciseNavigationViewModel()
    private val app = AppNavigationViewModel()
    private lateinit var logout: LogoutViewModel
    private var cameras = 0
    private var owners = 0
    private val calls = AtomicInteger()
    private fun show(response: () -> ApiResponse = { ApiResponse(204, "") }) {
        session.activate(TokenResponse("account-A", "refresh-A", "Bearer"))
        navigation.openMy()
        val repo = AuthRepository(AuthApi(AuthApiTransport { path, _ ->
            if (path.endsWith("/logout")) { calls.incrementAndGet(); response() }
            else ApiResponse(200,"""{"accessToken":"account-B","refreshToken":"refresh-B","tokenType":"Bearer"}""")
        }))
        val auth = AuthViewModel(repo, session)
        store.put("auth",auth)
        logout = LogoutViewModel(repo,session,{app.canLogout(navigation)},{ local ->
            app.resetAfterLogout(navigation);auth.resetAfterLogout(local)
        })
        store.put("logout",logout)
        compose.setContent { ScareTheme {
            AuthRoot(auth) {
                ScareApp(app,navigation,onLogout=logout::requestLogout,
                    factoryProvider={ owners++;error("No exercise owner expected") },
                    cameraContent={ _,_,_ -> cameras++ })
                LogoutDialogs(logout)
            }
        } }
    }
    private fun clickLogout() = compose.onNodeWithTag("my_logout").performScrollTo().assertIsEnabled().performClick()
    @After fun clean() { compose.runOnIdle { store.clear() } }
    @Test fun confirmationCancelPreservesMyAndAuthWithoutResources() {
        show();clickLogout()
        compose.onNodeWithTag("logout_dialog").assertExists()
        compose.onNodeWithTag("logout_cancel").performClick()
        compose.onNodeWithTag("logout_dialog").assertDoesNotExist()
        compose.runOnIdle { assertTrue(session.isAuthenticated.value);assertEquals(0,calls.get());assertEquals(0,cameras);assertEquals(0,owners) }
    }
    @Test fun successfulLogoutReturnsLoginAndDifferentAccountStartsHome() {
        show();clickLogout();compose.onNodeWithTag("logout_confirm").performClick()
        compose.waitUntil(5000) { !session.isAuthenticated.value }
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithTag("my_content").assertDoesNotExist()
        compose.onNodeWithTag("auth_login_email").performTextInput("b@example.test")
        compose.onNodeWithTag("auth_login_password").performTextInput("test-password")
        compose.onNodeWithTag("auth_login_submit").performScrollTo().performClick()
        compose.waitUntil(5000) { session.isAuthenticated.value }
        compose.onNodeWithTag("home_content").assertExists()
        compose.runOnIdle { assertEquals("account-B",session.accessToken());assertEquals(1,calls.get());assertEquals(0,cameras);assertEquals(0,owners) }
    }
    @Test fun failureCanRetryWithoutDroppingSession() {
        var attempts=0
        show { if (++attempts==1) throw IOException() else ApiResponse(204,"") }
        clickLogout();compose.onNodeWithTag("logout_confirm").performClick()
        compose.waitUntil(5000) { logout.state.value.stage==LogoutStage.FAILED }
        compose.onNodeWithText("다시 시도").assertExists()
        compose.runOnIdle { assertTrue(session.isAuthenticated.value) }
        compose.onNodeWithTag("logout_confirm").performClick()
        compose.waitUntil(5000) { !session.isAuthenticated.value }
        compose.onNodeWithTag("auth_login").assertExists()
        assertEquals(2,calls.get())
    }
    @Test fun localOnlyLogoutHasSeparateConfirmationAndHonestLoginNotice() {
        show { ApiResponse(503,"") };clickLogout();compose.onNodeWithTag("logout_confirm").performClick()
        compose.waitUntil(5000) { logout.state.value.stage==LogoutStage.FAILED }
        compose.onNodeWithTag("logout_local").performClick()
        compose.onNodeWithText("이 기기에서 로그아웃합니다.",substring=true).assertExists()
        compose.onNodeWithTag("logout_cancel").performClick()
        compose.runOnIdle { assertTrue(session.isAuthenticated.value) }
        compose.onNodeWithTag("logout_local").performClick();compose.onNodeWithTag("logout_confirm").performClick()
        compose.waitUntil(5000) { !session.isAuthenticated.value }
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithText("이 기기에서 로그아웃했습니다. 서버 로그아웃 여부는 확인되지 않았어요.").assertExists()
    }
    @Test fun submittingConsumesBackAndDuplicateConfirm() {
        val release=CountDownLatch(1)
        try {
            show { check(release.await(10,TimeUnit.SECONDS));ApiResponse(204,"") }
            clickLogout();compose.onNodeWithTag("logout_confirm").performClick()
            compose.waitUntil(5000) { calls.get()==1 }
            compose.onNodeWithTag("logout_loading").assertExists()
            compose.onNodeWithTag("logout_confirm").assertDoesNotExist()
            compose.runOnIdle { logout.confirm();logout.requestLogout();logout.cancel() }
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("logout_loading").assertExists()
            assertTrue(session.isAuthenticated.value);assertEquals(1,calls.get())
        } finally { release.countDown() }
        compose.waitUntil(5000) { !session.isAuthenticated.value }
    }
}
