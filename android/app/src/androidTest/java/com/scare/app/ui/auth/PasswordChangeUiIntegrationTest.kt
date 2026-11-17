package com.scare.app.ui.auth

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import com.google.gson.JsonParser
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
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

class PasswordChangeUiIntegrationTest {
    @get:Rule val compose=createComposeRule()
    private val store=ViewModelStore()
    private val session=InMemoryAuthSession()
    private val nav=ExerciseNavigationViewModel()
    private val app=AppNavigationViewModel()
    private lateinit var change:PasswordChangeViewModel
    private val calls=AtomicInteger()
    private var serverPassword="OldPass1!"
    private val fresh="NewPass2@"
    private var cameras=0
    private var owners=0
    private fun show(response: ((String) -> ApiResponse)?=null) {
        session.activate(TokenResponse("account-A","refresh-A","Bearer"));nav.openMy()
        val api=UserApi(object:UserApiTransport {
            override fun getMe(token:String):ApiResponse=error("No profile call expected")
            override fun changePassword(token:String,body:String):ApiResponse {
                calls.incrementAndGet()
                if(response!=null)return response(body)
                val json=JsonParser.parseString(body).asJsonObject
                if(json["currentPassword"].asString!=serverPassword)return ApiResponse(400,"""{"code":"PASSWORD_MISMATCH"}""")
                serverPassword=json["newPassword"].asString;return ApiResponse(204,"")
            }
        })
        val auth=AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { _,body ->
            if(JsonParser.parseString(body).asJsonObject["password"].asString==serverPassword)
                ApiResponse(200,"""{"accessToken":"new-login","refreshToken":"new-refresh","tokenType":"Bearer"}""")
            else ApiResponse(401,"""{"code":"AUTH_INVALID_CREDENTIALS"}""")
        })),session)
        store.put("auth",auth)
        change=PasswordChangeViewModel(PasswordChangeRepository(api,session),session,{app.canLogout(nav)},{app.resetAfterLogout(nav);auth.passwordChanged()})
        store.put("change",change)
        compose.setContent {ScareTheme {AuthRoot(auth) {
            ScareApp(app,nav,onChangePassword=change::open,factoryProvider={owners++;error("Unexpected exercise owner")},cameraContent={_,_,_->cameras++})
            PasswordChangeRoute(change)
        }}}
    }
    private fun click(tag:String)=compose.onNodeWithTag(tag).performScrollTo().performClick()
    private fun input(tag:String,value:String)=compose.onNodeWithTag(tag).performScrollTo().performTextInput(value)
    private fun fill(current:String="OldPass1!",replacement:String=fresh,confirmation:String=fresh) {
        input("password_current",current);input("password_new",replacement);input("password_confirmation",confirmation)
    }
    private fun masked(tag:String, expected:Boolean) {
        val config=compose.onNodeWithTag(tag).fetchSemanticsNode().config
        val raw=config[SemanticsProperties.InputText].text
        val displayed=config[SemanticsProperties.EditableText].text
        assertTrue(raw.isNotEmpty())
        assertEquals(if(expected) "\u2022".repeat(raw.length) else raw,displayed)
    }
    private fun open()=click("my_change_password")
    @After fun cleanup(){compose.runOnIdle {store.clear()}}
    @Test fun menuOpensThreeMaskedFieldsAndVisibilityToggleWithoutExerciseResources(){
        show();open();fill()
        listOf("password_current","password_new","password_confirmation").forEach {
            masked(it,true)
        }
        click("password_new_visibility")
        masked("password_new",false)
        click("password_new_visibility");masked("password_new",true)
        click("password_change_cancel")
        compose.onNodeWithTag("password_change_screen").assertDoesNotExist()
        compose.runOnIdle {assertTrue(session.isAuthenticated.value);assertEquals(0,calls.get());assertEquals(0,cameras);assertEquals(0,owners)}
    }
    @Test fun mismatchedConfirmationDoesNotCallServer(){
        show();open();fill(confirmation="Different2!");click("password_change_submit")
        compose.onNodeWithText("새 비밀번호와 확인 값이 일치하지 않습니다.").assertExists()
        assertEquals(0,calls.get());assertTrue(session.isAuthenticated.value)
    }
    @Test fun wrongCurrentPasswordShowsErrorAndAllowsRetry(){
        show();open();fill(current="wrong");click("password_change_submit")
        compose.waitUntil(5000){change.state.value.result==PasswordChangeResult.CURRENT_MISMATCH}
        compose.onNodeWithText("현재 비밀번호가 일치하지 않습니다.").assertExists()
        assertTrue(session.isAuthenticated.value)
        compose.onNodeWithTag("password_current").performScrollTo().performTextReplacement("OldPass1!")
        click("password_change_submit");compose.waitUntil(5000){!session.isAuthenticated.value}
        compose.onNodeWithTag("auth_login").assertExists();assertEquals(2,calls.get())
    }
    @Test fun successfulChangeReturnsLoginRejectsOldAndAcceptsNewPassword(){
        show();open();fill();click("password_change_submit")
        compose.waitUntil(5000){!session.isAuthenticated.value}
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithText("비밀번호가 변경되었습니다. 새 비밀번호로 다시 로그인해 주세요.").assertExists()
        input("auth_login_email","test@example.test");input("auth_login_password","OldPass1!");click("auth_login_submit")
        compose.waitUntil(5000){compose.onAllNodesWithText("이메일 또는 비밀번호가 올바르지 않습니다.").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("auth_login_password").performScrollTo().performTextReplacement(fresh)
        click("auth_login_submit");compose.waitUntil(5000){session.isAuthenticated.value}
        compose.onNodeWithTag("home_content").assertExists();assertEquals(1,calls.get())
    }
    @Test fun networkUnknownNeverResendsEvenAfterReopen(){
        show{throw IOException()};open();fill();click("password_change_submit")
        compose.waitUntil(5000){change.state.value.result==PasswordChangeResult.OUTCOME_UNKNOWN}
        compose.onNodeWithTag("password_change_submit").assertIsNotEnabled()
        compose.onNodeWithText("변경 여부를 확인할 수 없습니다.",substring=true).assertExists()
        click("password_change_cancel");open()
        compose.onNodeWithTag("password_change_submit").assertIsNotEnabled()
        assertTrue(session.isAuthenticated.value);assertEquals(1,calls.get())
    }
    @Test fun submittingBlocksDuplicateAndBack(){
        val release=CountDownLatch(1)
        try {
            show{check(release.await(10,TimeUnit.SECONDS));ApiResponse(204,"")};open();fill();click("password_change_submit")
            compose.waitUntil(5000){calls.get()==1}
            compose.onNodeWithTag("password_change_submit").assertIsNotEnabled()
            compose.onNodeWithTag("password_change_cancel").assertIsNotEnabled()
            compose.runOnIdle {change.submit("OldPass1!",fresh,fresh);change.close()}
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("password_change_screen").assertExists();assertTrue(session.isAuthenticated.value)
        }finally{release.countDown()}
        compose.waitUntil(5000){!session.isAuthenticated.value};assertEquals(1,calls.get())
    }
}