package com.scare.app.auth

import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.auth.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AuthIntegrationTest {
    private val proofBody = """{"verificationTicket":"${"p".repeat(43)}"}"""
    private val tokenBody = """{"accessToken":"test-access","refreshToken":"test-refresh","tokenType":"Bearer"}"""
    private fun repo(status: Int, body: String = "") = AuthRepository(AuthApi(AuthApiTransport { path, _ -> if (path.endsWith("verify-code") && status == 204) ApiResponse(200, proofBody) else ApiResponse(status, body) }))
    private fun verifiedRepo(status: Int, body: String) = AuthRepository(AuthApi(AuthApiTransport { path, _ ->
        if (path.endsWith("verify-code")) ApiResponse(200, proofBody) else ApiResponse(status, body)
    }))
    private fun failure(result: AuthResult<*>, expected: AuthProblem) =
        assertEquals(expected, (result as AuthResult.Failure).problem)
    private suspend fun settle(vm: AuthViewModel) {
        withTimeout(5000) { while (vm.state.value.submitting) delay(1) }
    }
    @Test fun sendExactEmail204() = runBlocking {
        var request = ""
        val r = AuthRepository(AuthApi(AuthApiTransport { path, body ->
            assertEquals("/api/v1/auth/email/send-code", path); request = body; ApiResponse(204, "")
        }))
        assertTrue(r.sendVerificationCode("A@example.com") is AuthResult.Success)
        assertEquals("""{"email":"A@example.com"}""", request)
    }
    @Test fun verifyPreservesLeadingZero() = runBlocking {
        val r = AuthRepository(AuthApi(AuthApiTransport { path, body ->
            assertEquals("/api/v1/auth/email/verify-code", path)
            assertEquals("""{"email":"a@b.c","verificationCode":"012345"}""", body)
            ApiResponse(200, proofBody)
        }))
        assertTrue(r.verifyCode("a@b.c", "012345") is AuthResult.Success)
    }
    @Test fun rejectsInvalidCodeLocally() = runBlocking {
        val r = AuthRepository(AuthApi(AuthApiTransport { _, _ -> error("must not send") }))
        listOf("12345", "1234567", "abcdef", "１２３４５６", "").forEach {
            failure(r.verifyCode("a@b.c", it), AuthProblem.VALIDATION)
        }
    }
    @Test fun invalidCodeMapping() = runBlocking {
        failure(repo(400, """{"code":"EMAIL_INVALID_CODE","message":"expired"}""").verifyCode("a", "012345"), AuthProblem.INVALID_CODE)
    }
    @Test fun expiredCodeMapping() = runBlocking {
        failure(repo(400, """{"code":"EMAIL_CODE_EXPIRED"}""").verifyCode("a", "012345"), AuthProblem.EXPIRED_CODE)
    }
    @Test fun signup201WithoutTokens() = runBlocking {
        val r = verifiedRepo(201, """{"id":1}""")
        r.verifyCode("a", "012345")
        assertTrue(r.signup("a", "x") is AuthResult.Success)
    }
    @Test fun duplicateEmailMapping() = runBlocking {
        val r = verifiedRepo(409, """{"code":"USER_ALREADY_EXISTS"}""")
        r.verifyCode("a", "012345")
        failure(r.signup("a", "x"), AuthProblem.ALREADY_EXISTS)
    }
    @Test fun notVerifiedMapping() = runBlocking {
        failure(repo(400, """{"code":"EMAIL_NOT_VERIFIED"}""").signup("a", "x"), AuthProblem.NOT_VERIFIED)
    }
    @Test fun validLogin() = runBlocking {
        val result = repo(200, tokenBody).login("a", "x") as AuthResult.Success
        assertEquals("test-access", result.value.accessToken)
    }
    @Test fun invalidCredentialsMapping() = runBlocking {
        failure(repo(401, """{"code":"AUTH_INVALID_CREDENTIALS","message":"anything"}""").login("a", "x"), AuthProblem.INVALID_CREDENTIALS)
    }
    @Test fun malformedTokensRejected() = runBlocking {
        listOf("{}", "null", "[]", "not json", """{"accessToken":3}""").forEach {
            failure(repo(200, it).login("a", "x"), AuthProblem.INVALID_RESPONSE)
        }
    }
    @Test fun blankAccessRejected() = runBlocking {
        failure(repo(200, tokenBody.replace("test-access", " ")).login("a", "x"), AuthProblem.INVALID_RESPONSE)
    }
    @Test fun blankRefreshRejected() = runBlocking {
        failure(repo(200, tokenBody.replace("test-refresh", "")).login("a", "x"), AuthProblem.INVALID_RESPONSE)
    }
    @Test fun wrongTypeRejected() = runBlocking {
        failure(repo(200, tokenBody.replace("Bearer", "bearer")).login("a", "x"), AuthProblem.INVALID_RESPONSE)
    }
    @Test fun unexpectedSuccessStatusRejected() = runBlocking {
        failure(repo(201, tokenBody).login("a", "x"), AuthProblem.INVALID_RESPONSE)
    }
    @Test fun blankCredentialsNeverDispatch() = runBlocking {
        val r = AuthRepository(AuthApi(AuthApiTransport { _, _ -> error("must not send") }))
        failure(r.login("", "x"), AuthProblem.VALIDATION)
        failure(r.signup("a", " "), AuthProblem.VALIDATION)
        failure(r.sendVerificationCode(" "), AuthProblem.VALIDATION)
    }
    @Test fun networkServerAndMissingConfiguration() = runBlocking {
        failure(AuthRepository(AuthApi(AuthApiTransport { _, _ -> throw IOException("offline") })).login("a", "x"), AuthProblem.UNAVAILABLE)
        failure(repo(503).sendVerificationCode("a"), AuthProblem.SERVER_ERROR)
        failure(AuthRepository(null).login("a", "x"), AuthProblem.NOT_CONFIGURED)
    }
    @Test fun sessionInitiallyEmptyAndActivationProvidesToken() {
        val s = InMemoryAuthSession()
        assertFalse(s.isAuthenticated.value); assertNull(s.accessToken())
        s.activate(TokenResponse("test-access", "test-refresh", "Bearer"))
        assertTrue(s.isAuthenticated.value); assertEquals("test-access", s.accessToken())
    }
    @Test fun invalidSessionActivationRejected() {
        val s = InMemoryAuthSession()
        assertThrows(IllegalArgumentException::class.java) { s.activate(TokenResponse("", "r", "Bearer")) }
        assertFalse(s.isAuthenticated.value)
    }
    @Test fun signupNeedsVerifiedEmailAndConfirmation() = runBlocking {
        var calls = 0
        val s = InMemoryAuthSession()
        val vm = AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { path, _ -> calls++; if (path.endsWith("verify-code")) ApiResponse(200, proofBody) else ApiResponse(204, "") })), s, this)
        vm.signup("a", "x", "x")
        assertEquals(AuthProblem.NOT_VERIFIED, vm.state.value.problem); assertEquals(0, calls)
        vm.verifyCode("a", "012345"); settle(vm)
        vm.signup("a", "x", "different")
        assertEquals(AuthProblem.VALIDATION, vm.state.value.problem); assertEquals(1, calls)
        assertFalse(s.isAuthenticated.value)
    }
    @Test fun emailEditAndChangeBackInvalidatesVerification() = runBlocking {
        val vm = AuthViewModel(repo(204), InMemoryAuthSession(), this)
        vm.verifyCode("a", "012345"); settle(vm); assertTrue(vm.state.value.emailVerified)
        vm.emailChanged("b"); assertFalse(vm.state.value.emailVerified)
        vm.emailChanged("a"); vm.signup("a", "x", "x")
        assertEquals(AuthProblem.NOT_VERIFIED, vm.state.value.problem)
    }
    @Test fun staleVerifyResponseIgnored() = runBlocking {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val vm = AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { _, _ ->
            entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); ApiResponse(204, "")
        })), InMemoryAuthSession(), this)
        vm.verifyCode("a", "012345"); yield()
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        vm.emailChanged("b"); vm.emailChanged("a")
        release.countDown(); settle(vm)
        assertFalse(vm.state.value.emailVerified)
    }
    @Test fun duplicateSubmitAndBusyNavigationBlocked() = runBlocking {
        var calls = 0
        val vm = AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { path, _ -> calls++; if (path.endsWith("verify-code")) ApiResponse(200, proofBody) else ApiResponse(204, "") })), InMemoryAuthSession(), this)
        vm.sendCode("a"); vm.sendCode("a"); vm.navigate(AuthDestination.SIGNUP)
        assertEquals(AuthDestination.LOGIN, vm.state.value.destination)
        settle(vm); assertEquals(1, calls)
        assertEquals(AuthNotice.CODE_SENT, vm.state.value.notice)
    }
    @Test fun signupReturnsLoginWithoutAuthentication() = runBlocking {
        val s = InMemoryAuthSession()
        val vm = AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { path, _ ->
            if (path.endsWith("verify-code")) ApiResponse(200, proofBody) else ApiResponse(if (path.endsWith("signup")) 201 else 204, "")
        })), s, this)
        vm.navigate(AuthDestination.SIGNUP)
        vm.verifyCode("a", "012345"); settle(vm)
        vm.signup("a", "x", "x"); settle(vm)
        assertEquals(AuthDestination.LOGIN, vm.state.value.destination)
        assertEquals(AuthNotice.SIGNUP_COMPLETE, vm.state.value.notice)
        assertFalse(s.isAuthenticated.value); assertNull(s.accessToken())
    }
    @Test fun failedLoginDoesNotAuthenticate() = runBlocking {
        val s = InMemoryAuthSession()
        val vm = AuthViewModel(repo(401, """{"code":"AUTH_INVALID_CREDENTIALS"}"""), s, this)
        vm.login("a", "x"); settle(vm)
        assertFalse(s.isAuthenticated.value); assertEquals(AuthProblem.INVALID_CREDENTIALS, vm.state.value.problem)
    }
    @Test fun successfulLoginKeepsTokensOutOfUiState() = runBlocking {
        val s = InMemoryAuthSession()
        val vm = AuthViewModel(repo(200, tokenBody), s, this)
        vm.login("a", "x"); settle(vm)
        assertTrue(s.isAuthenticated.value)
        assertFalse(vm.state.value.toString().contains("test-access"))
        assertFalse(vm.state.value.toString().contains("test-refresh"))
    }
    @Test fun unconfiguredOwnerHasNoFakeHost() {
        val owner = AppIntegrationViewModel("")
        assertFalse(owner.configurationAvailable); assertNull(owner.persistence); assertNull(owner.recordRepository)
    }
    @Test fun unsafeHttpsRootsRejected() {
        listOf("http://localhost:8080", "https://user:pass@example.test", "https://example.test/path",
            "https://example.test?key=x", "https://example.test#x").forEach {
            assertThrows(IllegalArgumentException::class.java) { AuthHttpsTransport(it) }
        }
    }
    @Test fun publicAuthTransportRejectsRecordPathBeforeConnection() {
        assertThrows(IllegalArgumentException::class.java) {
            AuthHttpsTransport("https://example.test").post("/api/v1/exercise-records", "{}")
        }
    }
    @Test fun retainedOwnerKeepsRepositoryAndSession() {
        val store = ViewModelStore()
        val factory = AppIntegrationViewModel.factory("https://example.test")
        val first = ViewModelProvider(store, factory)[AppIntegrationViewModel::class.java]
        val again = ViewModelProvider(store, factory)[AppIntegrationViewModel::class.java]
        assertSame(first, again); assertSame(first.recordRepository, again.recordRepository)
        assertSame(first.persistence, again.persistence); assertSame(first.session, again.session)
        store.clear()
    }
    @Test fun resendInvalidatesVerificationEvenWhenResponseIsLost() = runBlocking {
        val vm = AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { path, _ ->
            if (path.endsWith("send-code")) throw IOException("response lost")
            ApiResponse(200, proofBody)
        })), InMemoryAuthSession(), this)
        vm.verifyCode("a", "012345"); settle(vm)
        assertTrue(vm.state.value.emailVerified)
        vm.sendCode("a")
        assertFalse(vm.state.value.emailVerified)
        settle(vm)
        vm.signup("a", "x", "x")
        assertEquals(AuthProblem.NOT_VERIFIED, vm.state.value.problem)
    }
    @Test fun disposedAuthOwnerCannotActivateFromLateLogin() = runBlocking {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val session = InMemoryAuthSession()
        val vm = AuthViewModel(AuthRepository(AuthApi(AuthApiTransport { _, _ ->
            entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); ApiResponse(200, tokenBody)
        })), session, this)
        val store = ViewModelStore()
        store.put("auth", vm)
        vm.login("a", "x"); yield()
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        store.clear()
        release.countDown(); settle(vm)
        assertFalse(session.isAuthenticated.value)
        assertNull(session.accessToken())
    }
}
