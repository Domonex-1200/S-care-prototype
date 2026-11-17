package com.scare.app.auth

import com.google.gson.GsonBuilder
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.auth.*
import com.scare.app.presentation.my.*
import com.scare.app.presentation.navigation.*
import com.scare.app.presentation.records.*
import com.scare.app.session.SessionTestFixture
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LogoutIntegrationTest {
    private fun session() = InMemoryAuthSession().also { it.activate(TokenResponse("account-A", "refresh-A", "Bearer")) }
    private fun repo(transport: AuthApiTransport) = AuthRepository(AuthApi(transport))
    private fun ok() = repo(AuthApiTransport { _, _ -> ApiResponse(204, "") })
    private suspend fun settle(vm: LogoutViewModel) {
        withTimeout(5000) { while (vm.state.value.stage == LogoutStage.SUBMITTING) delay(1) }
    }
    @Test fun exactLogoutJsonAnd204Only() = runBlocking {
        val refresh = "refresh-\"quoted\\value"
        val repository = repo(AuthApiTransport { path, body ->
            assertEquals("/api/v1/auth/logout", path)
            assertEquals(refresh, com.google.gson.JsonParser.parseString(body).asJsonObject["refreshToken"].asString)
            assertEquals(1, com.google.gson.JsonParser.parseString(body).asJsonObject.size())
            ApiResponse(204, "")
        })
        assertTrue(repository.logout(refresh) is AuthResult.Success)
        listOf(200, 400, 401, 403, 500, 302).forEach { code ->
            assertTrue(repo(AuthApiTransport { _, _ -> ApiResponse(code, "not a success") }).logout("refresh") is AuthResult.Failure)
        }
    }
    @Test fun missingRefreshAndMissingConfigurationNeverSend() = runBlocking {
        val never = repo(AuthApiTransport { _, _ -> error("must not send") })
        assertEquals(AuthProblem.VALIDATION, (never.logout("") as AuthResult.Failure).problem)
        assertEquals(AuthProblem.VALIDATION, (never.logout("x".repeat(513)) as AuthResult.Failure).problem)
        assertEquals(AuthProblem.NOT_CONFIGURED, (AuthRepository(null).logout("refresh") as AuthResult.Failure).problem)
    }
    @Test fun networkFailureAndCancellationAreNotSuccess() = runBlocking {
        val repository = repo(AuthApiTransport { _, _ -> throw IOException("offline") })
        assertEquals(AuthProblem.UNAVAILABLE, (repository.logout("refresh") as AuthResult.Failure).problem)
        try {
            repo(AuthApiTransport { _, _ -> throw CancellationException() }).logout("refresh")
            fail("cancellation must propagate")
        } catch (_: CancellationException) { }
    }
    @Test fun transportStillRejectsInsecureHostsAndUnrelatedPaths() {
        listOf("http://example.test", "https://user@example.test", "https://example.test/path").forEach {
            assertThrows(IllegalArgumentException::class.java) { AuthHttpsTransport(it) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            AuthHttpsTransport("https://example.test").post("/api/v1/users/me", "{}")
        }
        assertFalse(LogoutRequest("secret-value").toString().contains("secret-value"))
    }
    @Test fun confirmationAndCancelKeepTokensAndRevision() = runBlocking {
        val s = session(); val revision = s.authContextRevision.value
        val vm = LogoutViewModel(repo(AuthApiTransport { _, _ -> error("must not send") }), s, { true }, { fail() }, this)
        vm.requestLogout(); assertEquals(LogoutStage.CONFIRMING, vm.state.value.stage)
        vm.cancel(); assertEquals(LogoutStage.NONE, vm.state.value.stage)
        assertTrue(s.isAuthenticated.value); assertEquals("account-A", s.accessToken())
        assertEquals(revision, s.authContextRevision.value)
    }
    @Test fun successClearsBothTokensAndAdvancesRevisionExactlyOnce() = runBlocking {
        val s = session(); val revision = s.authContextRevision.value; var callbacks = 0
        val vm = LogoutViewModel(ok(), s, { true }, { local -> assertFalse(local); callbacks++ }, this)
        vm.requestLogout(); vm.confirm(); settle(vm)
        assertFalse(s.isAuthenticated.value); assertNull(s.accessToken()); assertNull(s.logoutContext())
        assertEquals(revision+1, s.authContextRevision.value); assertEquals(1, callbacks)
        vm.confirm(); vm.confirmLocalLogout(); assertEquals(1, callbacks)
    }
    @Test fun duplicateClicksAndBackCannotClearInFlightRequest() = runBlocking {
        val started = CountDownLatch(1); val release = CountDownLatch(1); var calls = 0
        val s = session()
        val vm = LogoutViewModel(repo(AuthApiTransport { _, _ -> calls++; started.countDown(); check(release.await(5, TimeUnit.SECONDS)); ApiResponse(204, "") }), s, { true }, {}, this)
        try {
            vm.requestLogout(); vm.confirm()
            withContext(Dispatchers.IO) { assertTrue(started.await(5, TimeUnit.SECONDS)) }
            repeat(5) { vm.confirm(); vm.requestLogout(); vm.cancel(); vm.requestLocalLogout() }
            assertEquals(LogoutStage.SUBMITTING, vm.state.value.stage); assertTrue(s.isAuthenticated.value)
        } finally { release.countDown() }
        settle(vm); assertEquals(1, calls)
    }
    @Test fun failurePreservesSessionAndRetryCanSucceed() = runBlocking {
        val s = session(); var attempts = 0
        val vm = LogoutViewModel(repo(AuthApiTransport { _, _ -> if (++attempts == 1) throw IOException() else ApiResponse(204, "") }), s, { true }, {}, this)
        vm.requestLogout(); vm.confirm(); settle(vm)
        assertEquals(LogoutStage.FAILED, vm.state.value.stage); assertTrue(s.isAuthenticated.value)
        vm.confirm(); settle(vm); assertEquals(2, attempts); assertFalse(s.isAuthenticated.value)
    }
    @Test fun localLogoutRequiresFailureAndSecondConfirmation() = runBlocking {
        val s = session(); var local: Boolean? = null
        val vm = LogoutViewModel(repo(AuthApiTransport { _, _ -> ApiResponse(503, "") }), s, { true }, { local = it }, this)
        vm.requestLogout(); vm.requestLocalLogout(); vm.confirmLocalLogout(); assertTrue(s.isAuthenticated.value)
        vm.confirm(); settle(vm); vm.requestLocalLogout()
        assertEquals(LogoutStage.LOCAL_CONFIRMING, vm.state.value.stage)
        vm.cancelLocalLogout(); assertEquals(LogoutStage.FAILED, vm.state.value.stage)
        assertTrue(s.isAuthenticated.value)
        vm.requestLocalLogout(); vm.confirmLocalLogout(); assertEquals(true, local); assertFalse(s.isAuthenticated.value)
    }
    @Test fun missingSessionCannotRequestLogout() = runBlocking {
        val vm = LogoutViewModel(ok(), InMemoryAuthSession(), { true }, { fail() }, this)
        vm.requestLogout(); vm.confirm(); assertEquals(LogoutStage.NONE, vm.state.value.stage)
    }
    @Test fun lateLogoutCannotClearNewLoginAndDialogCanBeOpenedForNewAccount() = runBlocking {
        val started = CountDownLatch(1); val release = CountDownLatch(1); val done = CountDownLatch(1)
        val s = session(); var callbacks = 0
        val vm = LogoutViewModel(repo(AuthApiTransport { _, _ -> started.countDown(); check(release.await(5, TimeUnit.SECONDS)); done.countDown(); ApiResponse(204, "") }), s, { true }, { callbacks++ }, this)
        try {
            vm.requestLogout(); vm.confirm()
            withContext(Dispatchers.IO) { assertTrue(started.await(5, TimeUnit.SECONDS)) }
            s.activate(TokenResponse("account-B", "refresh-B", "Bearer"))
            vm.requestLogout(); assertEquals(LogoutStage.CONFIRMING, vm.state.value.stage)
        } finally { release.countDown() }
        withContext(Dispatchers.IO) { assertTrue(done.await(5, TimeUnit.SECONDS)) }; coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals("account-B", s.accessToken()); assertEquals(0, callbacks)
        assertEquals(LogoutStage.CONFIRMING, vm.state.value.stage); vm.cancel()
    }
    @Test fun capturedContextCannotClearLaterLoginEvenWhenSameAccessTokenIsReused() {
        val s = session(); val old = s.logoutContext()!!
        s.activate(TokenResponse("account-A", "different-refresh", "Bearer"))
        assertFalse(s.clearIfCurrent(old)); assertTrue(s.isAuthenticated.value)
        val current = s.logoutContext()!!; assertTrue(s.clearIfCurrent(current)); assertFalse(s.clearIfCurrent(current))
    }
    @Test fun logoutGuardRechecksBeforeDispatchAndLocalClear() = runBlocking {
        val s = session(); var allowed = true; var calls = 0
        val vm = LogoutViewModel(repo(AuthApiTransport { _, _ -> calls++; ApiResponse(503, "") }), s, { allowed }, {}, this)
        vm.requestLogout(); allowed = false; vm.confirm()
        assertEquals(LogoutStage.BLOCKED, vm.state.value.stage); assertEquals(0, calls)
        vm.cancel(); allowed = true; vm.requestLogout(); vm.confirm(); settle(vm)
        vm.requestLocalLogout(); allowed = false; vm.confirmLocalLogout()
        assertTrue(s.isAuthenticated.value); assertEquals(LogoutStage.BLOCKED, vm.state.value.stage)
    }
    @Test fun exerciseAndResultBoundariesCannotBeDroppedByLogout() = runBlocking {
        val nav = ExerciseNavigationViewModel(); val app = AppNavigationViewModel(); val s = session()
        nav.openExerciseSelection(); nav.selectExercise(ExerciseType.SQUAT); nav.continueFromDetail()
        nav.editRepetitions("1"); nav.editSets("1"); nav.startRepetitionSession()
        val entry = nav.sessionEntry
        val vm = LogoutViewModel(repo(AuthApiTransport { _, _ -> error("must not send") }), s, { app.canLogout(nav) }, {}, this)
        vm.requestLogout(); vm.confirm(); assertEquals(LogoutStage.BLOCKED, vm.state.value.stage)
        assertSame(entry, nav.sessionEntry); assertTrue(s.isAuthenticated.value)
        val f = SessionTestFixture(1,1); f.start(); f.emit(1)
        assertTrue(nav.showResult(entry!!, f.state))
        assertNotNull(nav.recordSaveSnapshot); assertFalse(app.canLogout(nav))
        vm.cancel(); vm.requestLogout(); vm.confirm(); assertTrue(s.isAuthenticated.value)
    }
    @Test fun logoutClearsProfileDraftAndRecordsBeforeAnotherAccountEnters() = runBlocking {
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
            val vm = LogoutViewModel(ok(),s,{true},{profile.leave();records.clearForAuthChange()},this)
            vm.requestLogout();vm.confirm();settle(vm)
            assertNull(profile.state.value.profile);assertNull(profile.state.value.edit)
            assertTrue(records.state.value.calendar.workoutDates.isEmpty());assertNull(records.state.value.detail)
            account="B";s.activate(TokenResponse("account-B","refresh-B","Bearer"));profile.enter();records.enter()
            withTimeout(5000) { while(profile.state.value.status==MyProfileStatus.LOADING || records.state.value.status==RecordsLoadStatus.LOADING) delay(1) }
            assertEquals("Account B",profile.state.value.profile?.nickname);assertEquals("b@example.test",profile.state.value.profile?.email);assertEquals(RecordsLoadStatus.EMPTY,records.state.value.status)
        } finally { profile.leave();records.leave() }
    }
    @Test fun authResetReturnsLoginAndPreservesLocalOnlyWarning() = runBlocking {
        val auth = AuthViewModel(ok(),session(),this)
        auth.navigate(AuthDestination.SIGNUP);auth.emailChanged("old@example.test")
        auth.resetAfterLogout(true)
        assertEquals(AuthDestination.LOGIN,auth.state.value.destination);assertEquals("",auth.state.value.signupEmail)
        assertEquals(AuthNotice.LOCAL_LOGOUT,auth.state.value.notice)
    }

    @Test fun delayedLoginCannotReactivateSessionAfterLogoutReset() = runBlocking {
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        val s = InMemoryAuthSession()
        val auth = AuthViewModel(repo(AuthApiTransport { _, _ ->
            started.countDown(); check(release.await(5, TimeUnit.SECONDS))
            ApiResponse(200,"""{"accessToken":"old-login","refreshToken":"old-refresh","tokenType":"Bearer"}""")
        }),s,this)
        try {
            auth.login("old@example.test","test-password")
            withContext(Dispatchers.IO) { assertTrue(started.await(5,TimeUnit.SECONDS)) }
            s.activate(TokenResponse("another-login","another-refresh","Bearer"))
            assertTrue(s.clearIfCurrent(s.logoutContext()!!))
            auth.resetAfterLogout(false)
        } finally { release.countDown() }
        coroutineContext[Job]!!.children.toList().joinAll()
        assertFalse(s.isAuthenticated.value);assertNull(s.accessToken())
        assertFalse(auth.state.value.submitting);assertEquals(AuthDestination.LOGIN,auth.state.value.destination)
    }
    @Test fun clearAccountInvalidatesDelayedRecordsResponse() = runBlocking {
        val started=CountDownLatch(1);val release=CountDownLatch(1)
        val repository=ExerciseRecordRepository(ExerciseRecordApi(ApiTransport { _,_,_,_,_ ->
            started.countDown();check(release.await(5,TimeUnit.SECONDS))
            ApiResponse(200,"""{"content":[],"page":0,"size":100,"totalElements":0,"totalPages":0}""")
        }),session())
        val records=RecordsViewModel(repository,requestScope=this)
        try {
            records.enter()
            withContext(Dispatchers.IO) { assertTrue(started.await(5,TimeUnit.SECONDS)) }
            records.clearForAuthChange()
        } finally { release.countDown() }
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(RecordsLoadStatus.LOADING,records.state.value.status)
        assertTrue(records.state.value.calendar.selectedRecords.isEmpty());assertNull(records.state.value.detail)
    }
}