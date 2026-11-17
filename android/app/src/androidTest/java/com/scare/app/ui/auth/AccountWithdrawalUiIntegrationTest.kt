package com.scare.app.ui.auth

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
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

class AccountWithdrawalUiIntegrationTest {
    @get:Rule val compose=createComposeRule()
    private val store=ViewModelStore()
    private val session=InMemoryAuthSession()
    private val nav=ExerciseNavigationViewModel()
    private val app=AppNavigationViewModel()
    private lateinit var withdrawal:AccountWithdrawalViewModel
    private val calls=AtomicInteger()
    private var cameras=0
    private var owners=0
    private fun show(response:()->ApiResponse={ApiResponse(204,"")}){
        session.activate(TokenResponse("A","RA","Bearer"));nav.openMy()
        val auth=AuthViewModel(AuthRepository(null),session);store.put("auth",auth)
        val repo=AccountWithdrawalRepository(UserApi(object:UserApiTransport{
            override fun getMe(token:String):ApiResponse=error("Not GET")
            override fun withdraw(token:String):ApiResponse{calls.incrementAndGet();return response()}
        }),session)
        withdrawal=AccountWithdrawalViewModel(repo,session,{app.canLogout(nav)},{confirmed->app.resetAfterLogout(nav);auth.accountWithdrawalEnded(confirmed)})
        store.put("withdrawal",withdrawal)
        compose.setContent{ScareTheme{AuthRoot(auth){
            ScareApp(app,nav,onWithdraw=withdrawal::open,factoryProvider={owners++;error("Unexpected exercise owner")},cameraContent={_,_,_->cameras++})
            AccountWithdrawalRoute(withdrawal)
        }}}
    }
    private fun click(tag:String)=compose.onNodeWithTag(tag).performScrollTo().performClick()
    private fun open()=click("my_withdrawal")
    private fun submit(){open();click("withdrawal_proceed");compose.onNodeWithTag("withdrawal_confirm").performClick()}
    @After fun cleanup(){compose.runOnIdle{store.clear()}}
    @Test fun menuAndNoticeDoNotCallApiAndCancelKeepsSession(){
        show();open()
        compose.onNodeWithTag("withdrawal_screen").assertExists()
        compose.onNodeWithTag("withdrawal_retention").assertTextContains("개인정보와 운동 기록은 즉시 물리 삭제되지 않습니다.",substring=true)
        compose.onNodeWithText("탈퇴 후 이 계정으로 로그인",substring=true).assertExists()
        assertEquals(0,calls.get());click("withdrawal_cancel")
        compose.onNodeWithTag("withdrawal_screen").assertDoesNotExist()
        compose.runOnIdle{assertTrue(session.isAuthenticated.value);assertEquals(0,cameras);assertEquals(0,owners)}
    }
    @Test fun finalConfirmationCanBeCancelledWithoutSendingDelete(){
        show();open();click("withdrawal_proceed")
        compose.onNodeWithTag("withdrawal_confirmation").assertExists()
        compose.onNodeWithTag("withdrawal_confirm_cancel").performClick()
        compose.onNodeWithTag("withdrawal_confirmation").assertDoesNotExist()
        assertEquals(0,calls.get());assertTrue(session.isAuthenticated.value)
    }
    @Test fun confirmed204ReturnsLoginAndShowsWithdrawalCompletion(){
        show();submit();compose.waitUntil(5000){!session.isAuthenticated.value}
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithText("회원 탈퇴가 완료되었습니다.",substring=true).assertExists()
        compose.onNodeWithTag("my_content").assertDoesNotExist();assertEquals(1,calls.get())
    }
    @Test fun authenticationFailurePreservesSessionAndDoesNotShowSuccess(){
        show{ApiResponse(401,"")};submit()
        compose.waitUntil(5000){withdrawal.state.value.stage==AccountWithdrawalStage.RESULT}
        compose.onNodeWithTag("withdrawal_status").assertTextContains("탈퇴 성공이 확인되지 않았습니다.",substring=true)
        compose.onNodeWithTag("withdrawal_local").assertExists();assertTrue(session.isAuthenticated.value)
        compose.onNodeWithTag("auth_login").assertDoesNotExist()
    }
    @Test fun responseLossNeverResendsAndLocalRecoveryNeverClaimsWithdrawal(){
        show{throw IOException()};submit()
        compose.waitUntil(5000){withdrawal.state.value.stage==AccountWithdrawalStage.RESULT}
        compose.onNodeWithTag("withdrawal_status").assertTextContains("탈퇴 여부가 불확실합니다.",substring=true)
        click("withdrawal_cancel");open()
        compose.onNodeWithTag("withdrawal_proceed").assertDoesNotExist();assertEquals(1,calls.get())
        click("withdrawal_local");compose.onNodeWithTag("withdrawal_confirm_cancel").performClick()
        assertTrue(session.isAuthenticated.value)
        click("withdrawal_local");compose.onNodeWithTag("withdrawal_confirm").performClick()
        compose.waitUntil(5000){!session.isAuthenticated.value}
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithText("이 기기의 인증만 정리했습니다. 서버 탈퇴 성공 여부는 확인되지 않았습니다.").assertExists()
        compose.onNodeWithText("회원 탈퇴가 완료되었습니다.",substring=true).assertDoesNotExist();assertEquals(1,calls.get())
    }
    @Test fun alreadyWithdrawn403IsShownAsServerStatusNot204Success(){
        show{ApiResponse(403,"""{"code":"USER_WITHDRAWN"}""")};submit()
        compose.waitUntil(5000){withdrawal.state.value.stage==AccountWithdrawalStage.RESULT}
        compose.onNodeWithTag("withdrawal_status").assertTextContains("이미 탈퇴된 계정",substring=true)
        assertTrue(session.isAuthenticated.value)
        compose.onNodeWithTag("withdrawal_proceed").assertDoesNotExist()
    }
    @Test fun inFlightBlocksBackAndDuplicateActions(){
        val release=CountDownLatch(1)
        try{
            show{check(release.await(10,TimeUnit.SECONDS));ApiResponse(204,"")};submit()
            compose.waitUntil(5000){calls.get()==1}
            compose.onNodeWithTag("withdrawal_proceed").assertIsNotEnabled()
            compose.onNodeWithTag("withdrawal_cancel").assertIsNotEnabled()
            compose.runOnIdle{withdrawal.confirm();withdrawal.close();withdrawal.requestLocalExit()}
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("withdrawal_screen").assertExists();assertTrue(session.isAuthenticated.value)
        }finally{release.countDown()}
        compose.waitUntil(5000){!session.isAuthenticated.value};assertEquals(1,calls.get())
    }
}