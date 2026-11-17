package com.scare.app.profile

import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.presentation.auth.AppIntegrationViewModel
import com.scare.app.presentation.my.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class UserProfileTest {
    private val body = """{"id":7,"email":"profile@example.test","role":"ROLE_USER",
        "createdAt":"2026-11-01T01:02:03Z","updatedAt":"2026-11-02T01:02:03Z",
        "nickname":"실제 닉네임","gender":"FEMALE","height":165.5,"weight":60.2,
        "birthDate":"1995-05-10","status":"ACTIVE","provider":"LOCAL"}"""
    private val nullBody = body.replace("\"실제 닉네임\"", "null").replace("\"FEMALE\"", "null")
        .replace("165.5", "null").replace("60.2", "null").replace("\"1995-05-10\"", "null")
    private fun repo(transport: UserApiTransport, provider: AccessTokenProvider = AccessTokenProvider { "profile-test-T" }) =
        UserProfileRepository(UserApi(transport), provider)
    private suspend fun settle(vm: MyProfileViewModel) {
        withTimeout(5000) { while (vm.state.value.status == MyProfileStatus.LOADING) delay(1) }
    }
    private suspend fun CoroutineScope.withModel(transport: UserApiTransport,
        revision: MutableStateFlow<Long> = MutableStateFlow(0),
        provider: AccessTokenProvider = AccessTokenProvider { "profile-test-T" },
        action: suspend (MyProfileViewModel) -> Unit) {
        val vm = MyProfileViewModel(repo(transport, provider), revision, this)
        try { action(vm) } finally { vm.leave() }
    }
    @Test fun allFieldsParseFromActualSchema() = runBlocking {
        val caller = Thread.currentThread()
        val result = repo(UserApiTransport {
            assertEquals("profile-test-T", it); assertNotSame(caller, Thread.currentThread())
            ApiResponse(200, body)
        }).getMyProfile() as UserProfileReadResult.Content
        val p = result.profile
        assertEquals(7L, p.id); assertEquals("profile@example.test", p.email)
        assertEquals(ProfileRole.ROLE_USER, p.role); assertEquals("실제 닉네임", p.nickname)
        assertEquals(ProfileGender.FEMALE, p.gender); assertEquals(165.5, p.height!!, 0.0)
        assertEquals(60.2, p.weight!!, 0.0); assertEquals(LocalDate.of(1995, 5, 10), p.birthDate)
        assertEquals(Instant.parse("2026-11-01T01:02:03Z"), p.createdAt)
        assertEquals(Instant.parse("2026-11-02T01:02:03Z"), p.updatedAt)
        assertEquals(ProfileStatus.ACTIVE, p.status); assertEquals(ProfileProvider.LOCAL, p.provider)
        assertFalse(p.toString().contains(p.email))
    }
    @Test fun nullableFieldsStayNullWithoutDefaults() = runBlocking {
        val p = (repo(UserApiTransport { ApiResponse(200, nullBody) }).getMyProfile() as UserProfileReadResult.Content).profile
        assertNull(p.nickname); assertNull(p.gender); assertNull(p.height); assertNull(p.weight); assertNull(p.birthDate)
    }
    @Test fun absentTokenNeverDispatches() = runBlocking {
        assertEquals(UserProfileReadResult.Unauthenticated,
            repo(UserApiTransport { error("must not dispatch") }, AccessTokenProvider { null }).getMyProfile())
    }
    @Test fun http401IsUnauthenticated() = runBlocking {
        assertEquals(UserProfileReadResult.Unauthenticated, repo(UserApiTransport { ApiResponse(401, "") }).getMyProfile())
    }
    @Test fun http403AndOtherErrorsKeepStatus() = runBlocking {
        listOf(403, 404, 500, 302).forEach {
            assertEquals(UserProfileReadResult.Rejected(it), repo(UserApiTransport { _ -> ApiResponse(it, "not a profile") }).getMyProfile())
        }
    }
    @Test fun connectionFailureIsNotMissingProfile() = runBlocking {
        assertEquals(UserProfileReadResult.NetworkUnavailable, repo(UserApiTransport { throw IOException("offline") }).getMyProfile())
    }
    @Test fun invalidJsonAndMissingRequiredFieldsAreRejected() = runBlocking {
        val values = listOf("not json", "null", "[]", "{}", "{id:7}",
            body.replace("\"email\":\"profile@example.test\",", ""),
            body.replace("\"ROLE_USER\"", "\"UNKNOWN\""), body.replace("\"id\":7", "\"id\":7.5"),
            body.replace("\"id\":7", "\"id\":null"), body.replace("165.5", "\"165.5\""),
            body.replace("\"1995-05-10\"", "\"1995-02-30\""), body + "{}")
        for (json in values) assertEquals(UserProfileReadResult.InvalidResponse,
            repo(UserApiTransport { ApiResponse(200, json) }).getMyProfile())
    }
    @Test fun cancellationPropagatesNormally() = runBlocking {
        assertThrows(CancellationException::class.java) {
            runBlocking { repo(UserApiTransport { throw CancellationException("cancelled") }).getMyProfile() }
        }
        Unit
    }
    @Test fun responseFromDifferentTokenContextIsNotReturned() = runBlocking {
        var token = "old-profile-T"
        val r = repo(UserApiTransport { token = "new-profile-T"; ApiResponse(200, body) }, AccessTokenProvider { token })
        assertEquals(UserProfileReadResult.AuthContextChanged, r.getMyProfile())
    }
    @Test fun unconfiguredApiIsExplicit() = runBlocking {
        assertEquals(UserProfileReadResult.NotConfigured,
            UserProfileRepository(null, AccessTokenProvider { "profile-test-T" }).getMyProfile())
    }
    @Test fun loadingContentAndDuplicateRequestGuard() = runBlocking {
        var calls = 0
        withModel(UserApiTransport { calls++; ApiResponse(200, body) }) { vm ->
            vm.enter(); vm.enter(); vm.refresh()
            assertEquals(MyProfileStatus.LOADING, vm.state.value.status)
            settle(vm)
            assertEquals(MyProfileStatus.CONTENT, vm.state.value.status)
            assertEquals(1, calls)
        }
    }
    @Test fun errorRetryThenContent() = runBlocking {
        var calls = 0
        withModel(UserApiTransport { ApiResponse(if (++calls == 1) 500 else 200, body) }) { vm ->
            vm.enter(); settle(vm); assertEquals(MyProfileStatus.ERROR, vm.state.value.status)
            assertNull(vm.state.value.profile)
            vm.refresh(); settle(vm); assertEquals(MyProfileStatus.CONTENT, vm.state.value.status)
            assertEquals(2, calls)
        }
    }
    @Test fun viewModelUnauthenticatedIsNotNullableContent() = runBlocking {
        withModel(UserApiTransport { ApiResponse(401, "") }) { vm ->
            vm.enter(); settle(vm)
            assertEquals(MyProfileStatus.UNAUTHENTICATED, vm.state.value.status)
            assertNull(vm.state.value.profile)
        }
    }
    @Test fun reentryRefreshesAndLeaveClearsPii() = runBlocking {
        var calls = 0
        withModel(UserApiTransport { calls++; ApiResponse(200, body) }) { vm ->
            vm.enter(); settle(vm); vm.leave()
            assertNull(vm.state.value.profile)
            vm.enter(); settle(vm); assertEquals(2, calls)
        }
    }
    @Test fun disposedScreenIgnoresDelayedSuccess() = runBlocking {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        withModel(UserApiTransport {
            entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); ApiResponse(200, body)
        }) { vm ->
            vm.enter(); yield(); assertTrue(entered.await(5, TimeUnit.SECONDS))
            vm.leave(); release.countDown()
            coroutineContext[Job]!!.children.toList().joinAll()
            assertNull(vm.state.value.profile)
        }
    }
    @Test fun contextChangeRemovesOldProfileAndFetchesCurrentUser() = runBlocking {
        val revision = MutableStateFlow(0L)
        var token = "old-profile-T"
        withModel(UserApiTransport { ApiResponse(200, if (it == "old-profile-T") body else body.replace("profile@example.test", "new@example.test")) },
            revision, AccessTokenProvider { token }) { vm ->
            vm.enter(); settle(vm)
            assertEquals("profile@example.test", vm.state.value.profile?.email)
            token = "new-profile-T"; revision.value++
            withTimeout(5000) { while (vm.state.value.authRevision != 1L) delay(1) }
            settle(vm)
            assertEquals("new@example.test", vm.state.value.profile?.email)
        }
    }
    @Test fun lateOldContextResultCannotOverwriteNewContext() = runBlocking {
        val revision = MutableStateFlow(0L)
        var token = "old-profile-T"
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        withModel(UserApiTransport {
            if (it == "old-profile-T") { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) }
            ApiResponse(200, if (it == "old-profile-T") body else body.replace("profile@example.test", "new@example.test"))
        }, revision, AccessTokenProvider { token }) { vm ->
            vm.enter(); yield(); assertTrue(entered.await(5, TimeUnit.SECONDS))
            token = "new-profile-T"; revision.value++
            withTimeout(5000) { while (vm.state.value.authRevision != 1L) delay(1) }
            settle(vm); release.countDown()
            assertEquals("new@example.test", vm.state.value.profile?.email)
        }
    }
    @Test fun sessionNotificationIsTokenFreeAndDoesNotAlterValidation() {
        val session = InMemoryAuthSession()
        assertEquals(0L, session.authContextRevision.value)
        session.activate(TokenResponse("test-A", "test-R", "Bearer"))
        assertEquals(1L, session.authContextRevision.value)
        session.activate(TokenResponse("test-A", "test-R2", "Bearer"))
        assertEquals(2L, session.authContextRevision.value)
        assertThrows(IllegalArgumentException::class.java) { session.activate(TokenResponse("", "r", "Bearer")) }
        assertEquals(2L, session.authContextRevision.value)
        session.activate(TokenResponse("test-B", "test-R3", "Bearer"))
        assertEquals(3L, session.authContextRevision.value)
    }
    private class Connection(url: URL, private val bytes: ByteArray) : HttpURLConnection(url) {
        var disconnected = false
        override fun connect() {}
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getResponseCode() = 200
        override fun getInputStream() = bytes.inputStream()
    }
    @Test fun transportUsesOnlyMeGetBearerAndNoRedirects() {
        lateinit var connection: Connection
        val client = UserHttpsTransport("https://example.test", connectionFactory = {
            assertEquals("https://example.test/api/v1/users/me", it.toString())
            Connection(it, body.toByteArray()).also { c -> connection = c }
        })
        assertEquals(200, client.getMe("transport-test-T").status)
        assertEquals("GET", connection.requestMethod)
        assertEquals("Bearer transport-test-T", connection.getRequestProperty("Authorization"))
        assertFalse(connection.instanceFollowRedirects)
        assertEquals(15_000, connection.connectTimeout); assertEquals(15_000, connection.readTimeout)
        assertTrue(connection.disconnected)
    }
    @Test fun unsafeUrlsAndEmptyTokensRejected() {
        listOf("", "http://localhost:8080", "https://user:pass@example.test", "https://example.test/path",
            "https://example.test?x=1", "https://example.test#x").forEach {
            assertThrows(IllegalArgumentException::class.java) { UserHttpsTransport(it) }
        }
        assertThrows(IllegalArgumentException::class.java) { UserHttpsTransport("https://example.test").getMe("") }
        assertThrows(IllegalArgumentException::class.java) { UserHttpsTransport("https://example.test").getMe("T\r\nHeader") }
    }
    @Test fun responseSizeLimitDisconnects() {
        lateinit var connection: Connection
        val transport = UserHttpsTransport("https://example.test", connectionFactory = {
            Connection(it, ByteArray(2 * 1024 * 1024 + 1)).also { c -> connection = c }
        })
        assertThrows(IOException::class.java) { transport.getMe("size-test-T") }
        assertTrue(connection.disconnected)
    }
    @Test fun ownerReusesSessionAndRepositoryAcrossProviderRecreation() {
        var token: String? = null
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return AppIntegrationViewModel("https://example.test", userTransport = UserApiTransport {
                    token = it; ApiResponse(200, body)
                }) as T
            }
        }
        val owner = ViewModelProvider(store, factory)[AppIntegrationViewModel::class.java]
        owner.session.activate(TokenResponse("owner-profile-test", "owner-refresh-test", "Bearer"))
        runBlocking { assertTrue(owner.userProfileRepository.getMyProfile() is UserProfileReadResult.Content) }
        assertEquals("owner-profile-test", token)
        val again = ViewModelProvider(store, factory)[AppIntegrationViewModel::class.java]
        assertSame(owner.userProfileRepository, again.userProfileRepository)
        assertSame(owner.session, again.session)
        store.clear()
    }
}
