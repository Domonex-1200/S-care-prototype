package com.scare.app.auth

import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.auth.*
import com.scare.app.presentation.navigation.*
import com.scare.app.analysis.common.ExerciseType
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import com.google.gson.GsonBuilder
import com.scare.app.presentation.my.*
import com.scare.app.presentation.records.*
import java.time.LocalDate
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AccountWithdrawalIntegrationTest {
    private fun session()=InMemoryAuthSession().also{it.activate(TokenResponse("account-A","refresh-A","Bearer"))}
    private fun repo(s:InMemoryAuthSession, action:(String)->ApiResponse)=AccountWithdrawalRepository(UserApi(object:UserApiTransport{
        override fun getMe(token:String):ApiResponse=error("Not a GET")
        override fun withdraw(token:String)=action(token)
    }),s)
    private fun ok(s:InMemoryAuthSession)=repo(s){ApiResponse(204,"")}
    private suspend fun settle(vm:AccountWithdrawalViewModel)=withTimeout(5000){while(vm.state.value.stage==AccountWithdrawalStage.SUBMITTING)delay(1)}
    private fun submit(vm:AccountWithdrawalViewModel){vm.open();vm.requestConfirmation();vm.confirm()}
    private class Connection(url:URL):HttpURLConnection(url){
        var closed=false
        override fun connect(){}
        override fun disconnect(){closed=true}
        override fun usingProxy()=false
        override fun getResponseCode()=204
        override fun getInputStream()="".byteInputStream()
        override fun getOutputStream():java.io.OutputStream=error("DELETE must not send a body")
    }
    @Test fun exactDeleteHasBearerNoBodyNoRedirectAndExistingLimits(){
        lateinit var conn:Connection
        val client=UserHttpsTransport("https://example.test",connectionFactory={url->
            assertEquals("https://example.test/api/v1/users/me",url.toString());Connection(url).also{conn=it}
        })
        client.withdraw("test-token")
        assertEquals("DELETE",conn.requestMethod);assertEquals("Bearer test-token",conn.getRequestProperty("Authorization"))
        assertFalse(conn.doOutput);assertNull(conn.getRequestProperty("Content-Type"));assertFalse(conn.instanceFollowRedirects)
        assertEquals(15000,conn.connectTimeout);assertEquals(15000,conn.readTimeout);assertTrue(conn.closed)
        assertThrows(IllegalArgumentException::class.java){UserHttpsTransport("http://example.test")}
        assertThrows(IllegalArgumentException::class.java){client.withdraw("bad\r\ntoken")}
    }
    @Test fun only204ConfirmsWithdrawalAndAllOtherStatusFamiliesStayDistinct()=runBlocking{
        val s=session()
        assertEquals(AccountWithdrawalResult.WITHDRAWN,ok(s).withdraw())
        assertEquals(AccountWithdrawalResult.UNAUTHENTICATED,repo(s){ApiResponse(401,"")}.withdraw())
        assertEquals(AccountWithdrawalResult.FORBIDDEN,repo(s){ApiResponse(403,"{}")} .withdraw())
        assertEquals(AccountWithdrawalResult.ALREADY_WITHDRAWN,repo(s){ApiResponse(403,"""{"code":"USER_WITHDRAWN"}""")}.withdraw())
        listOf(500,503).forEach{code->assertEquals(AccountWithdrawalResult.SERVER_UNCERTAIN,repo(s){ApiResponse(code,"")}.withdraw())}
        listOf(200,201,302,400,404).forEach{code->assertEquals(AccountWithdrawalResult.UNEXPECTED_UNCERTAIN,repo(s){ApiResponse(code,"")}.withdraw())}
        assertEquals(AccountWithdrawalResult.NETWORK_UNCERTAIN,repo(s){throw IOException()}.withdraw())
    }
    @Test fun malformedErrorIsNotTreatedAsAlreadyWithdrawn()=runBlocking{
        val s=session()
        listOf("not json","{\"code\":\"USER_WITHDRAWN\"} trailing","{\"code\":123}").forEach{
            assertEquals(AccountWithdrawalResult.FORBIDDEN,repo(s){_->ApiResponse(403,it)}.withdraw())
        }
    }
    @Test fun missingAuthAndConfigurationNeverDispatch()=runBlocking{
        assertEquals(AccountWithdrawalResult.UNAUTHENTICATED,repo(InMemoryAuthSession()){error("never")}.withdraw())
        assertEquals(AccountWithdrawalResult.NOT_CONFIGURED,AccountWithdrawalRepository(null,session()).withdraw())
    }
    @Test fun cancellationPropagates()=runBlocking{
        try{repo(session()){throw CancellationException()}.withdraw();fail("must propagate")}catch(_:CancellationException){}
    }
    @Test fun enteringScreenAndCancellingEitherStepNeverCallsApi()=runBlocking{
        val s=session();val vm=AccountWithdrawalViewModel(repo(s){error("never")},s,{true},{fail()},this)
        vm.open();assertTrue(vm.state.value.open);assertEquals(AccountWithdrawalStage.INFO,vm.state.value.stage)
        vm.confirm();vm.close();assertTrue(s.isAuthenticated.value)
        vm.open();vm.requestConfirmation();assertEquals(AccountWithdrawalStage.CONFIRMING,vm.state.value.stage)
        vm.cancelConfirmation();assertEquals(AccountWithdrawalStage.INFO,vm.state.value.stage)
        vm.close();assertTrue(s.isAuthenticated.value)
    }
    @Test fun finalConfirmationClearsOnlyCurrentSessionOnce()=runBlocking{
        val s=session();val revision=s.authContextRevision.value;var calls=0;var cleanups=0
        val vm=AccountWithdrawalViewModel(repo(s){calls++;ApiResponse(204,"")},s,{true},{confirmed->assertTrue(confirmed);cleanups++},this)
        submit(vm);settle(vm)
        assertFalse(s.isAuthenticated.value);assertNull(s.accessToken());assertNull(s.logoutContext())
        assertEquals(revision+1,s.authContextRevision.value);assertEquals(1,cleanups);assertEquals(1,calls)
        vm.confirm();vm.confirmLocalExit();assertEquals(1,cleanups)
    }
    @Test fun pendingRequestRejectsDuplicateAndClose()=runBlocking{
        val start=CountDownLatch(1);val release=CountDownLatch(1);val s=session();var calls=0
        val vm=AccountWithdrawalViewModel(repo(s){calls++;start.countDown();check(release.await(5,TimeUnit.SECONDS));ApiResponse(204,"")},s,{true},{},this)
        try{
            submit(vm);withContext(Dispatchers.IO){assertTrue(start.await(5,TimeUnit.SECONDS))}
            repeat(4){vm.close();vm.open();vm.confirm();vm.requestConfirmation();vm.requestLocalExit()}
            assertTrue(vm.state.value.open);assertEquals(AccountWithdrawalStage.SUBMITTING,vm.state.value.stage);assertTrue(s.isAuthenticated.value)
        }finally{release.countDown()}
        settle(vm);assertEquals(1,calls)
    }
    @Test fun uncertainOutcomeCannotBeResentEvenAfterReopen()=runBlocking{
        val s=session();var calls=0
        val vm=AccountWithdrawalViewModel(repo(s){calls++;throw IOException()},s,{true},{fail()},this)
        submit(vm);settle(vm);assertEquals(AccountWithdrawalResult.NETWORK_UNCERTAIN,vm.state.value.result)
        repeat(4){vm.close();vm.open();vm.requestConfirmation();vm.confirm()}
        assertEquals(1,calls);assertTrue(s.isAuthenticated.value)
    }
    @Test fun localRecoveryRequiresSeparateConfirmationAndNeverClaimsSuccess()=runBlocking{
        val s=session();var confirmed:Boolean?=null
        val vm=AccountWithdrawalViewModel(repo(s){ApiResponse(503,"")},s,{true},{confirmed=it},this)
        vm.open();vm.requestLocalExit();vm.confirmLocalExit();assertTrue(s.isAuthenticated.value)
        vm.requestConfirmation();vm.confirm();settle(vm)
        vm.requestLocalExit();assertEquals(AccountWithdrawalStage.LOCAL_CONFIRMING,vm.state.value.stage)
        vm.cancelConfirmation();assertTrue(s.isAuthenticated.value)
        vm.requestLocalExit();vm.confirmLocalExit();assertEquals(false,confirmed);assertFalse(s.isAuthenticated.value)
    }
    @Test fun alreadyWithdrawn403IsNot204SuccessAndDoesNotClearAutomatically()=runBlocking{
        val s=session();var confirmed:Boolean?=null
        val vm=AccountWithdrawalViewModel(repo(s){ApiResponse(403,"""{"code":"USER_WITHDRAWN"}""")},s,{true},{confirmed=it},this)
        submit(vm);settle(vm);assertTrue(s.isAuthenticated.value);assertNull(confirmed)
        assertEquals(AccountWithdrawalResult.ALREADY_WITHDRAWN,vm.state.value.result)
        vm.requestLocalExit();vm.confirmLocalExit();assertEquals(false,confirmed)
    }
    @Test fun lateResponseCannotClearNewAccountOrApplyOldResult()=runBlocking{
        val start=CountDownLatch(1);val release=CountDownLatch(1);val s=session();var callbacks=0
        val vm=AccountWithdrawalViewModel(repo(s){start.countDown();check(release.await(5,TimeUnit.SECONDS));ApiResponse(204,"")},s,{true},{callbacks++},this)
        try{
            submit(vm);withContext(Dispatchers.IO){assertTrue(start.await(5,TimeUnit.SECONDS))}
            s.activate(TokenResponse("account-B","refresh-B","Bearer"));vm.open()
        }finally{release.countDown()}
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals("account-B",s.accessToken());assertEquals(0,callbacks);assertEquals(AccountWithdrawalStage.INFO,vm.state.value.stage)
    }
    @Test fun authChangeBeforeDispatchPreventsDelete()=runBlocking{
        val s=session();val vm=AccountWithdrawalViewModel(repo(s){error("never")},s,{true},{fail()},this)
        submit(vm);s.activate(TokenResponse("B","RB","Bearer"));coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals("B",s.accessToken())
    }
    @Test fun navigationBoundaryProtectsExerciseAndResult()=runBlocking{
        val s=session();val app=AppNavigationViewModel();val nav=ExerciseNavigationViewModel()
        val vm=AccountWithdrawalViewModel(repo(s){error("never")},s,{app.canLogout(nav)},{fail()},this)
        vm.open();nav.openExerciseSelection();nav.selectExercise(ExerciseType.SQUAT);nav.continueFromDetail();nav.editRepetitions("1");nav.editSets("1");nav.startRepetitionSession()
        vm.requestConfirmation();vm.confirm();assertEquals(AccountWithdrawalStage.INFO,vm.state.value.stage);assertTrue(s.isAuthenticated.value)
        val f=com.scare.app.session.SessionTestFixture(1,1);f.start();f.emit(1)
        assertTrue(nav.showResult(nav.sessionEntry!!,f.state));assertNotNull(nav.recordSaveSnapshot)
        vm.requestConfirmation();vm.confirm();assertTrue(s.isAuthenticated.value)
    }
    @Test fun successWaitsForSafeCleanupIfNavigationBecomesProtected()=runBlocking{
        val s=session();var allowed=true;var callbacks=0
        val vm=AccountWithdrawalViewModel(repo(s){allowed=false;ApiResponse(204,"")},s,{allowed},{confirmed->assertTrue(confirmed);callbacks++},this)
        submit(vm);settle(vm);assertTrue(s.isAuthenticated.value);assertEquals(AccountWithdrawalResult.WITHDRAWN,vm.state.value.result)
        allowed=true;vm.requestLocalExit();vm.confirmLocalExit();assertEquals(1,callbacks);assertFalse(s.isAuthenticated.value)
    }
    @Test fun completionAndRecoveryNoticesHaveDifferentMeanings()=runBlocking{
        val auth=AuthViewModel(AuthRepository(null),session(),this)
        auth.accountWithdrawalEnded(false);assertEquals(AuthNotice.WITHDRAWAL_UNCONFIRMED,auth.state.value.notice)
        auth.accountWithdrawalEnded(true);assertEquals(AuthNotice.ACCOUNT_WITHDRAWN,auth.state.value.notice)
        assertEquals(AuthDestination.LOGIN,auth.state.value.destination)
    }
    @Test fun withdrawalClearsProfileAndRecordsBeforeDifferentAccountEnters() = runBlocking {
        val s = session(); var account = "A"
        val body = """{"id":7,"email":"a@example.test","role":"ROLE_USER","createdAt":"2026-11-01T00:00:00Z","updatedAt":"2026-11-01T00:00:00Z","nickname":"Account A","gender":null,"height":null,"weight":null,"birthDate":null,"status":"ACTIVE","provider":"LOCAL"}"""
        val profile = MyProfileViewModel(UserProfileRepository(UserApi(UserApiTransport { ApiResponse(200, body.replace("Account A", "Account $account").replace("a@example.test", "${account.lowercase()}@example.test")) }),s), s.authContextRevision, this)
        val recordRepo = ExerciseRecordRepository(ExerciseRecordApi(ApiTransport { _, _, _, _, _ ->
            val rows = if (account == "A") listOf(ExerciseRecordResponse(1,"SQUAT","2026-11-07T00:00:00Z","2026-11-07T00:00:05Z",5000,1,null,null,null,"2026-11-07T00:00:05Z")) else emptyList()
            ApiResponse(200,GsonBuilder().serializeNulls().create().toJson(ExerciseRecordPageResponse(rows,0,100,rows.size.toLong(),if(rows.isEmpty())0 else 1)))
        }),s)
        val records = RecordsViewModel(recordRepo, today = { LocalDate.of(2026,11,7) }, requestScope = this)
        try {
            profile.enter(); records.enter()
            withTimeout(5000) { while(profile.state.value.status==MyProfileStatus.LOADING || records.state.value.status==RecordsLoadStatus.LOADING) delay(1) }
            assertEquals("Account A",profile.state.value.profile?.nickname); assertFalse(records.state.value.calendar.workoutDates.isEmpty())
            profile.beginEdit(); profile.changeNickname("private draft")
            val vm = AccountWithdrawalViewModel(ok(s),s,{true},{profile.leave();records.clearForAuthChange()},this)
            submit(vm);settle(vm)
            assertNull(profile.state.value.profile);assertNull(profile.state.value.edit)
            assertTrue(records.state.value.calendar.workoutDates.isEmpty());assertNull(records.state.value.detail)
            account="B";s.activate(TokenResponse("account-B","refresh-B","Bearer"));profile.enter();records.enter()
            withTimeout(5000) { while(profile.state.value.status==MyProfileStatus.LOADING || records.state.value.status==RecordsLoadStatus.LOADING) delay(1) }
            assertEquals("Account B",profile.state.value.profile?.nickname);assertEquals("b@example.test",profile.state.value.profile?.email);assertEquals(RecordsLoadStatus.EMPTY,records.state.value.status)
        } finally { profile.leave();records.leave() }
    }
}