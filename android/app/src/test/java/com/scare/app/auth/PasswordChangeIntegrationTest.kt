package com.scare.app.auth

import com.google.gson.JsonParser
import com.google.gson.GsonBuilder
import com.scare.app.presentation.my.*
import com.scare.app.presentation.records.*
import java.time.LocalDate
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.auth.*
import com.scare.app.presentation.navigation.*
import com.scare.app.analysis.common.ExerciseType
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PasswordChangeIntegrationTest {
    private val old = "OldPass1!"
    private val fresh = "NewPass2@"
    private fun session() = InMemoryAuthSession().also { it.activate(TokenResponse("account-A","refresh-A","Bearer")) }
    private fun transport(action: (String,String) -> ApiResponse) = object : UserApiTransport {
        override fun getMe(token: String): ApiResponse = error("not a profile request")
        override fun changePassword(token: String, body: String) = action(token,body)
    }
    private fun repository(s: InMemoryAuthSession, action: (String,String) -> ApiResponse) = PasswordChangeRepository(UserApi(transport(action)),s)
    private suspend fun settle(vm: PasswordChangeViewModel) = withTimeout(5000) { while(vm.state.value.submitting) delay(1) }
    @Test fun policyMatchesBackendIncludingAsciiAndBoundaryLengths() {
        listOf("Aa1!abcd", "Aa1!"+"x".repeat(16)).forEach { assertNull(passwordInputProblem("legacy",it,it)) }
        listOf("Aa1!abc", "Aa1!"+"x".repeat(17),"abcdefgh1!","ABCDEFGH1!","Abcdefgh!","Abcdefg1","Aa1! abcd","Aa1!한글ab","Aa1!abc\n").forEach {
            assertEquals(PasswordInputProblem.POLICY,passwordInputProblem(old,it,it))
        }
        assertNull(passwordInputProblem("legacy",fresh,fresh))
        assertEquals(PasswordInputProblem.REQUIRED,passwordInputProblem("",fresh,fresh))
        assertEquals(PasswordInputProblem.CONFIRMATION,passwordInputProblem(old,fresh,"different"))
        assertEquals(PasswordInputProblem.SAME,passwordInputProblem(old,old,old))
    }
    @Test fun apiSerializesOnlyServerFieldsSafely() = runBlocking {
        val s=session();val escaped="legacy-\"quote\\slash"
        val result=repository(s) { token,body ->
            assertEquals("account-A",token)
            val json=JsonParser.parseString(body).asJsonObject
            assertEquals(2,json.size());assertEquals(escaped,json["currentPassword"].asString)
            assertEquals(fresh,json["newPassword"].asString)
            assertFalse(body.contains("confirmation"));ApiResponse(204,"")
        }.change(escaped,fresh)
        assertEquals(PasswordChangeResult.CHANGED,result)
        assertFalse(PasswordChangeRequest(escaped,fresh).toString().contains(fresh))
    }
    @Test fun knownRejectionsAreSeparatedFromUnknownOutcomes() = runBlocking {
        val s=session()
        listOf("PASSWORD_MISMATCH" to PasswordChangeResult.CURRENT_MISMATCH,
            "PASSWORD_UNCHANGED" to PasswordChangeResult.UNCHANGED,"VALIDATION_ERROR" to PasswordChangeResult.VALIDATION).forEach { (code,result) ->
            assertEquals(result,repository(s){ _,_->ApiResponse(400,"""{"code":"$code"}""") }.change(old,fresh))
        }
        assertEquals(PasswordChangeResult.UNAUTHENTICATED,repository(s){ _,_->ApiResponse(401,"") }.change(old,fresh))
        assertEquals(PasswordChangeResult.FORBIDDEN,repository(s){ _,_->ApiResponse(403,"") }.change(old,fresh))
        listOf(200,201,302,500,503).forEach { status ->
            assertEquals(PasswordChangeResult.OUTCOME_UNKNOWN,repository(s){ _,_->ApiResponse(status,"") }.change(old,fresh))
        }
        listOf("not json","{}","{\"code\":\"PASSWORD_MISMATCH\"} trailing").forEach { body ->
            assertEquals(PasswordChangeResult.OUTCOME_UNKNOWN,repository(s){ _,_->ApiResponse(400,body) }.change(old,fresh))
        }
    }
    @Test fun missingAuthAndConfigurationDoNotDispatch() = runBlocking {
        assertEquals(PasswordChangeResult.UNAUTHENTICATED,repository(InMemoryAuthSession()){ _,_->error("never") }.change(old,fresh))
        assertEquals(PasswordChangeResult.NOT_CONFIGURED,PasswordChangeRepository(null,session()).change(old,fresh))
    }
    @Test fun cancellationPropagatesAndNetworkLossIsUnknown() = runBlocking {
        val s=session()
        assertEquals(PasswordChangeResult.OUTCOME_UNKNOWN,repository(s){ _,_->throw IOException() }.change(old,fresh))
        try { repository(s){ _,_->throw CancellationException() }.change(old,fresh);fail("must propagate") } catch(_:CancellationException) { }
    }
    private class Connection(url: URL) : HttpURLConnection(url) {
        val sent=ByteArrayOutputStream();var closed=false
        override fun setRequestMethod(value: String) { method=value }
        override fun connect() { }
        override fun disconnect() { closed=true }
        override fun usingProxy()=false
        override fun getOutputStream()=sent
        override fun getInputStream()="".byteInputStream()
        override fun getResponseCode()=204
    }
    @Test fun httpsTransportHasExactPatchPathBearerAndExistingLimits() {
        lateinit var conn:Connection
        val client=UserHttpsTransport("https://example.test",connectionFactory={ url ->
            assertEquals("https://example.test/api/v1/users/me/password",url.toString());Connection(url).also { conn=it }
        })
        client.changePassword("token","{}")
        assertEquals("PATCH",conn.requestMethod);assertEquals("Bearer token",conn.getRequestProperty("Authorization"))
        assertEquals("application/json; charset=UTF-8",conn.getRequestProperty("Content-Type"))
        assertEquals("{}",conn.sent.toString("UTF-8"));assertFalse(conn.instanceFollowRedirects)
        assertEquals(15000,conn.connectTimeout);assertEquals(15000,conn.readTimeout);assertTrue(conn.closed)
        assertThrows(IllegalArgumentException::class.java) { UserHttpsTransport("http://example.test") }
        assertThrows(IllegalArgumentException::class.java) { client.changePassword("bad\r\ntoken","{}") }
    }
    @Test fun validationAndCancelNeverCallApiOrClearSession() = runBlocking {
        val s=session();val vm=PasswordChangeViewModel(repository(s){ _,_->error("never") },s,{true},{fail()},this)
        vm.open();vm.submit(old,fresh,"different")
        assertEquals(PasswordInputProblem.CONFIRMATION,vm.state.value.inputProblem)
        vm.close();assertFalse(vm.state.value.open);assertTrue(s.isAuthenticated.value)
        assertFalse(vm.state.value.toString().contains(fresh))
    }
    @Test fun successClearsCurrentSessionOnceAndInvokesAccountCleanup() = runBlocking {
        val s=session();val revision=s.authContextRevision.value;var cleared=0
        val vm=PasswordChangeViewModel(repository(s){ _,_->ApiResponse(204,"") },s,{true},{cleared++},this)
        vm.open();vm.submit(old,fresh,fresh);settle(vm)
        assertNull(s.accessToken());assertNull(s.logoutContext());assertFalse(s.isAuthenticated.value)
        assertEquals(revision+1,s.authContextRevision.value);assertEquals(1,cleared);assertFalse(vm.state.value.open)
        vm.submit(old,fresh,fresh);assertEquals(1,cleared)
    }
    @Test fun wrongCurrentPasswordKeepsAuthAndUserCanRetry() = runBlocking {
        val s=session();var calls=0
        val vm=PasswordChangeViewModel(repository(s){ _,_->if(++calls==1) ApiResponse(400,"""{"code":"PASSWORD_MISMATCH"}""") else ApiResponse(204,"") },s,{true},{},this)
        vm.open();vm.submit(old,fresh,fresh);settle(vm)
        assertEquals(PasswordChangeResult.CURRENT_MISMATCH,vm.state.value.result);assertTrue(s.isAuthenticated.value)
        vm.submit(old,fresh,fresh);settle(vm);assertEquals(2,calls);assertFalse(s.isAuthenticated.value)
    }
    @Test fun responseLossBlocksEveryResendIncludingCloseReopen() = runBlocking {
        val s=session();var calls=0
        val vm=PasswordChangeViewModel(repository(s){ _,_->calls++;throw IOException() },s,{true},{fail()},this)
        vm.open();vm.submit(old,fresh,fresh);settle(vm)
        assertEquals(PasswordChangeResult.OUTCOME_UNKNOWN,vm.state.value.result);assertTrue(s.isAuthenticated.value)
        repeat(3){vm.submit(old,fresh,fresh);vm.close();vm.open()}
        assertEquals(1,calls);assertEquals(PasswordChangeResult.OUTCOME_UNKNOWN,vm.state.value.result)
    }
    @Test fun duplicateSubmitAndCloseDuringRequestAreIgnored() = runBlocking {
        val start=CountDownLatch(1);val release=CountDownLatch(1);var calls=0;val s=session()
        val vm=PasswordChangeViewModel(repository(s){ _,_->calls++;start.countDown();check(release.await(5,TimeUnit.SECONDS));ApiResponse(204,"") },s,{true},{},this)
        try {
            vm.open();vm.submit(old,fresh,fresh)
            withContext(Dispatchers.IO){assertTrue(start.await(5,TimeUnit.SECONDS))}
            repeat(4){vm.submit(old,fresh,fresh);vm.close();vm.open()}
            assertTrue(vm.state.value.open);assertTrue(vm.state.value.submitting);assertTrue(s.isAuthenticated.value)
        } finally {release.countDown()}
        settle(vm);assertEquals(1,calls)
    }
    @Test fun delayedSuccessCannotClearNewAccountOrApplyOldState() = runBlocking {
        val start=CountDownLatch(1);val release=CountDownLatch(1);val s=session();var cleanup=0
        val vm=PasswordChangeViewModel(repository(s){ _,_->start.countDown();check(release.await(5,TimeUnit.SECONDS));ApiResponse(204,"") },s,{true},{cleanup++},this)
        try {
            vm.open();vm.submit(old,fresh,fresh)
            withContext(Dispatchers.IO){assertTrue(start.await(5,TimeUnit.SECONDS))}
            s.activate(TokenResponse("account-B","refresh-B","Bearer"));vm.open()
        } finally {release.countDown()}
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals("account-B",s.accessToken());assertEquals(0,cleanup)
        assertFalse(vm.state.value.submitting);assertNull(vm.state.value.result)
    }
    @Test fun contextChangedBeforeQueuedDispatchPreventsApiCall() = runBlocking {
        val s=session();val vm=PasswordChangeViewModel(repository(s){ _,_->error("never") },s,{true},{fail()},this)
        vm.open();vm.submit(old,fresh,fresh);s.activate(TokenResponse("B","RB","Bearer"))
        coroutineContext[Job]!!.children.toList().joinAll();assertEquals("B",s.accessToken())
    }
    @Test fun navigationGuardProtectsExerciseAndSubmitBoundary() = runBlocking {
        val s=session();val nav=ExerciseNavigationViewModel();val app=AppNavigationViewModel()
        val vm=PasswordChangeViewModel(repository(s){ _,_->error("never") },s,{app.canLogout(nav)},{fail()},this)
        vm.open();nav.openExerciseSelection();nav.selectExercise(ExerciseType.SQUAT);nav.continueFromDetail();nav.startRepetitionSession()
        vm.submit(old,fresh,fresh);assertEquals(PasswordInputProblem.BLOCKED,vm.state.value.inputProblem)
        assertNotNull(nav.sessionEntry);assertTrue(s.isAuthenticated.value)
    }
    @Test fun fakeServerWorkflowRejectsOldPasswordAndAcceptsNewAfterSuccessfulChange() = runBlocking {
        val s=session();var serverPassword=old
        val auth=AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { _,body ->
            if(JsonParser.parseString(body).asJsonObject["password"].asString==serverPassword)
                ApiResponse(200,"""{"accessToken":"new-login","refreshToken":"new-refresh","tokenType":"Bearer"}""")
            else ApiResponse(401,"""{"code":"AUTH_INVALID_CREDENTIALS"}""")
        })),s,this)
        val vm=PasswordChangeViewModel(repository(s){ _,body ->serverPassword=JsonParser.parseString(body).asJsonObject["newPassword"].asString;ApiResponse(204,"") },s,{true},auth::passwordChanged,this)
        vm.open();vm.submit(old,fresh,fresh);settle(vm)
        assertEquals(AuthNotice.PASSWORD_CHANGED,auth.state.value.notice);assertFalse(s.isAuthenticated.value)
        auth.login("test@example.test",old);withTimeout(5000){while(auth.state.value.submitting) delay(1)}
        assertFalse(s.isAuthenticated.value);assertEquals(AuthProblem.INVALID_CREDENTIALS,auth.state.value.problem)
        auth.login("test@example.test",fresh);withTimeout(5000){while(auth.state.value.submitting) delay(1)}
        assertTrue(s.isAuthenticated.value);assertEquals("new-login",s.accessToken())
    }
    @Test fun passwordSuccessClearsProfileAndRecordsBeforeDifferentAccountEnters() = runBlocking {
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
            val vm = PasswordChangeViewModel(repository(s){ _,_->ApiResponse(204,"") },s,{true},{profile.leave();records.clearForAuthChange()},this)
            vm.open();vm.submit(old,fresh,fresh);settle(vm)
            assertNull(profile.state.value.profile);assertNull(profile.state.value.edit)
            assertTrue(records.state.value.calendar.workoutDates.isEmpty());assertNull(records.state.value.detail)
            account="B";s.activate(TokenResponse("account-B","refresh-B","Bearer"));profile.enter();records.enter()
            withTimeout(5000) { while(profile.state.value.status==MyProfileStatus.LOADING || records.state.value.status==RecordsLoadStatus.LOADING) delay(1) }
            assertEquals("Account B",profile.state.value.profile?.nickname);assertEquals("b@example.test",profile.state.value.profile?.email);assertEquals(RecordsLoadStatus.EMPTY,records.state.value.status)
        } finally { profile.leave();records.leave() }
    }
}