package com.scare.app.profile

import com.google.gson.JsonParser
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.my.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.net.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ProfileUpdateTest {
    private val body = """{"id":7,"email":"profile@example.test","role":"ROLE_USER",
        "createdAt":"2026-11-01T01:02:03Z","updatedAt":"2026-11-02T01:02:03Z",
        "nickname":"original","gender":"FEMALE","height":165.5,"weight":60.2,
        "birthDate":"1995-05-10","status":"ACTIVE","provider":"LOCAL"}"""
    private val parser = UserApi(UserApiTransport { ApiResponse(200, body) })
    private fun repository(transport: UserApiTransport, token: AccessTokenProvider = AccessTokenProvider { "test-token" }) =
        UserProfileRepository(UserApi(transport), token)
    private fun transport(patch: (String, String) -> ApiResponse) = object : UserApiTransport {
        override fun getMe(token: String) = ApiResponse(200, body)
        override fun patchMe(token: String, body: String) = patch(token, body)
    }
    private suspend fun waitUntil(predicate: () -> Boolean) { withTimeout(5000) { while (!predicate()) delay(1) } }
    private suspend fun CoroutineScope.model(t: UserApiTransport, revision: MutableStateFlow<Long> = MutableStateFlow(0),
        action: suspend (MyProfileViewModel) -> Unit) {
        val vm = MyProfileViewModel(repository(t), revision, this)
        try { vm.enter(); waitUntil { vm.state.value.status == MyProfileStatus.CONTENT }; vm.beginEdit(); action(vm) }
        finally { vm.leave() }
    }
    @Test fun jsonEscapesInputAndOmitsUnchangedFields() {
        var sent = ""
        UserApi(transport { token, json -> assertEquals("test-token", token); sent = json; ApiResponse(200, body) })
            .patchMe("test-token", ProfileUpdateRequest(nickname = "a\"\nb"))
        val obj = JsonParser.parseString(sent).asJsonObject
        assertEquals(setOf("nickname"), obj.keySet()); assertEquals("a\"\nb", obj["nickname"].asString)
    }
    @Test fun semanticUnchangedNumbersProduceEmptyRequest() {
        val p = parser.profile(body)
        val result = ProfileEditDraft.from(p).copy(height = "165.500").validate(p)
        assertFalse(result.request!!.hasChanges)
    }
    @Test fun allFieldsMapOnlyChangedValues() {
        val p = parser.profile(body)
        val request = ProfileEditDraft("new", ProfileGender.NONE, "180", "70", "2000-02-29").validate(p).request!!
        assertEquals("new", request.nickname); assertEquals(ProfileGender.NONE, request.gender)
        assertEquals(180.0, request.height!!, 0.0); assertEquals(70.0, request.weight!!, 0.0)
        assertEquals("2000-02-29", request.birthDate)
    }
    @Test fun invalidInputsAndClearingAreRejected() {
        val p = parser.profile(body); val d = ProfileEditDraft.from(p)
        listOf(d.copy(nickname = "x".repeat(256)) to ProfileEditProblem.NICKNAME_TOO_LONG,
            d.copy(height = "NaN") to ProfileEditProblem.INVALID_HEIGHT,
            d.copy(weight = "Infinity") to ProfileEditProblem.INVALID_WEIGHT,
            d.copy(height = "abc") to ProfileEditProblem.INVALID_HEIGHT,
            d.copy(birthDate = "2025-02-29") to ProfileEditProblem.INVALID_BIRTH_DATE,
            d.copy(nickname = "") to ProfileEditProblem.CANNOT_CLEAR,
            d.copy(height = "") to ProfileEditProblem.CANNOT_CLEAR).forEach { (draft, expected) ->
                assertEquals(expected, draft.validate(p).problem)
            }
        assertEquals(ProfileEditProblem.INVALID_HEIGHT, d.copy(height = "-1").validate(p).problem)
        assertEquals(ProfileEditProblem.INVALID_WEIGHT, d.copy(weight = "0").validate(p).problem)
        assertEquals(ProfileEditProblem.INVALID_BIRTH_DATE, d.copy(birthDate = "2999-01-01").validate(p).problem)
    }
    @Test fun dtoRejectsNonFiniteAndOversizeInput() {
        listOf<() -> Unit>({ ProfileUpdateRequest(height = Double.NaN) },
            { ProfileUpdateRequest(weight = Double.POSITIVE_INFINITY) },
            { ProfileUpdateRequest(nickname = "x".repeat(256)) }).forEach {
            try { it(); fail() } catch (_: IllegalArgumentException) {}
        }
    }
    @Test fun patchTransportRetainsSecurityAndBody() {
        val output = ByteArrayOutputStream()
        val c = object : HttpURLConnection(URL("https://example.test")) {
            override fun setRequestMethod(value: String) { method = value }
            override fun getOutputStream() = output
            override fun getResponseCode() = 200
            override fun getInputStream() = body.byteInputStream()
            override fun connect() {}
            override fun disconnect() {}
            override fun usingProxy() = false
        }
        var path = ""
        UserHttpsTransport("https://example.test", connectionFactory = { path = it.path; c })
            .patchMe("test-token", """{"nickname":"new"}""")
        assertEquals("/api/v1/users/me", path); assertEquals("PATCH", c.requestMethod)
        assertEquals("Bearer test-token", c.getRequestProperty("Authorization"))
        assertEquals("application/json; charset=UTF-8", c.getRequestProperty("Content-Type"))
        assertEquals("""{"nickname":"new"}""", output.toString("UTF-8"))
        assertFalse(c.instanceFollowRedirects); assertEquals(15000, c.connectTimeout); assertEquals(15000, c.readTimeout)
    }
    @Test fun repositoryMapsHttpAndMalformedResponses() = runBlocking {
        listOf(400, 403, 500).forEach { code ->
            assertEquals(UserProfileReadResult.Rejected(code),
                repository(transport { _, _ -> ApiResponse(code, "") }).updateMyProfile(ProfileUpdateRequest(nickname = "n")))
        }
        assertEquals(UserProfileReadResult.Unauthenticated, repository(transport { _, _ -> ApiResponse(401, "") })
            .updateMyProfile(ProfileUpdateRequest(nickname = "n")))
        assertEquals(UserProfileReadResult.InvalidResponse, repository(transport { _, _ -> ApiResponse(200, "{") })
            .updateMyProfile(ProfileUpdateRequest(nickname = "n")))
        assertEquals(UserProfileReadResult.NetworkUnavailable, repository(transport { _, _ -> throw IOException() })
            .updateMyProfile(ProfileUpdateRequest(nickname = "n")))
        assertEquals(UserProfileReadResult.Unauthenticated, repository(transport { _, _ -> error("unexpected") },
            AccessTokenProvider { null }).updateMyProfile(ProfileUpdateRequest(nickname = "n")))
    }
    @Test fun noChangesAndCancelNeverPatch() = runBlocking {
        model(transport { _, _ -> error("unexpected") }) { vm ->
            vm.saveEdit(); assertNull(vm.state.value.edit)
            vm.beginEdit(); vm.changeNickname("draft"); vm.cancelEdit(); assertNull(vm.state.value.edit)
        }
    }
    @Test fun successUsesCanonicalServerResponse() = runBlocking {
        model(transport { _, _ -> ApiResponse(200, body.replace("original", "server")) }) { vm ->
            vm.changeNickname("draft"); vm.saveEdit()
            waitUntil { vm.state.value.edit == null }
            assertEquals("server", vm.state.value.profile!!.nickname)
        }
    }
    @Test fun failedSaveRetainsDraftAndRetrySucceeds() = runBlocking {
        var calls = 0
        model(transport { _, _ -> if (++calls == 1) ApiResponse(400, "") else ApiResponse(200, body.replace("original", "saved")) }) { vm ->
            vm.changeNickname("draft"); vm.saveEdit()
            waitUntil { vm.state.value.edit?.saving == false }
            assertEquals("draft", vm.state.value.edit!!.draft.nickname)
            assertEquals(ProfileEditProblem.VALIDATION_REJECTED, vm.state.value.edit!!.problem)
            vm.saveEdit(); waitUntil { vm.state.value.edit == null }; assertEquals(2, calls)
        }
    }
    @Test fun savingBlocksDuplicateChangesAndCancel() = runBlocking {
        val started = CountDownLatch(1); val release = CountDownLatch(1); var calls = 0
        try {
            model(transport { _, _ -> calls++; started.countDown(); check(release.await(5, TimeUnit.SECONDS)); ApiResponse(200, body) }) { vm ->
                vm.changeNickname("draft"); vm.saveEdit(); waitUntil { started.count == 0L }
                vm.saveEdit(); vm.changeNickname("ignored"); vm.cancelEdit()
                assertEquals(1, calls); assertEquals("draft", vm.state.value.edit!!.draft.nickname)
                assertTrue(vm.state.value.edit!!.saving)
                release.countDown(); waitUntil { vm.state.value.edit == null }
            }
        } finally { release.countDown() }
    }
    @Test fun editingBlocksGetRefresh() = runBlocking {
        var gets = 0
        val t = object : UserApiTransport {
            override fun getMe(token: String): ApiResponse { gets++; return ApiResponse(200, body) }
        }
        model(t) { vm -> vm.changeNickname("draft"); vm.refresh(); yield()
            assertEquals(1, gets); assertEquals("draft", vm.state.value.edit!!.draft.nickname) }
    }
    @Test fun leaveRejectsDelayedSaveResult() = runBlocking {
        val started = CountDownLatch(1); val release = CountDownLatch(1)
        try {
            model(transport { _, _ -> started.countDown(); check(release.await(5, TimeUnit.SECONDS)); ApiResponse(200, body) }) { vm ->
                vm.changeNickname("draft"); vm.saveEdit(); waitUntil { started.count == 0L }
                vm.leave(); release.countDown(); delay(50)
                assertNull(vm.state.value.profile); assertNull(vm.state.value.edit)
            }
        } finally { release.countDown() }
    }
    @Test fun authRevisionClearsDraftAndRejectsOldResult() = runBlocking {
        val revision = MutableStateFlow(0L); val started = CountDownLatch(1); val release = CountDownLatch(1)
        try {
            model(transport { _, _ -> started.countDown(); check(release.await(5, TimeUnit.SECONDS)); ApiResponse(200, body.replace("original", "old-save")) }, revision) { vm ->
                vm.changeNickname("draft"); vm.saveEdit(); waitUntil { started.count == 0L }
                revision.value++; yield(); release.countDown()
                waitUntil { vm.state.value.authRevision == 1L && vm.state.value.status == MyProfileStatus.CONTENT }
                assertNull(vm.state.value.edit); assertEquals("original", vm.state.value.profile!!.nickname)
            }
        } finally { release.countDown() }
    }
    @Test fun repositoryRejectsChangedTokenAndPropagatesCancellation() = runBlocking {
        var token = "before"
        val repo = repository(transport { _, _ -> token = "after"; ApiResponse(200, body) },
            AccessTokenProvider { token })
        assertEquals(UserProfileReadResult.AuthContextChanged, repo.updateMyProfile(ProfileUpdateRequest(nickname = "n")))
        try {
            repository(transport { _, _ -> throw CancellationException("cancelled") })
                .updateMyProfile(ProfileUpdateRequest(nickname = "n"))
            fail("cancellation must propagate")
        } catch (_: CancellationException) {}
    }
    @Test fun wrongAccountResponseIsNotApplied() = runBlocking {
        model(transport { _, _ -> ApiResponse(200, body.replace("\"id\":7", "\"id\":8")) }) { vm ->
            vm.changeNickname("draft"); vm.saveEdit()
            waitUntil { vm.state.value.edit?.saving == false }
            assertEquals(7L, vm.state.value.profile!!.id)
            assertEquals("draft", vm.state.value.edit!!.draft.nickname)
            assertEquals(ProfileEditProblem.INVALID_RESPONSE, vm.state.value.edit!!.problem)
        }
    }
    @Test fun nullableFieldsAreOmittedWithoutInventedDefaults() {
        val p = parser.profile(body.replace("\"original\"", "null").replace("\"FEMALE\"", "null")
            .replace("165.5", "null").replace("60.2", "null").replace("\"1995-05-10\"", "null"))
        val d = ProfileEditDraft.from(p)
        assertFalse(d.validate(p).request!!.hasChanges)
        assertEquals(ProfileGender.NONE, d.copy(gender = ProfileGender.NONE).validate(p).request!!.gender)
    }
    @Test fun authChangeBeforeScheduledSavePreventsDispatch() = runBlocking {
        val revision = MutableStateFlow(0L)
        var patches = 0
        model(transport { _, _ -> patches++; ApiResponse(200, body) }, revision) { vm ->
            vm.changeNickname("draft"); vm.saveEdit()
            revision.value++
            yield()
            waitUntil { vm.state.value.authRevision == 1L && vm.state.value.status == MyProfileStatus.CONTENT }
            assertEquals(0, patches)
            assertNull(vm.state.value.edit)
        }
    }
}