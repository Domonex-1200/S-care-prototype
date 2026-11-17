package com.scare.app.ui.my

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.*
import androidx.compose.foundation.layout.*
import androidx.lifecycle.*
import com.scare.app.data.remote.*
import com.scare.app.presentation.auth.AppIntegrationViewModel
import com.scare.app.presentation.my.*
import com.scare.app.ui.theme.ScareTheme
import org.junit.*
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import java.net.URL

class ProfileEditIntegrationTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private val body = """{"id":1,"email":"actual@example.test","role":"ROLE_USER",
        "createdAt":"2026-11-01T00:00:00Z","updatedAt":"2026-11-02T00:00:00Z",
        "nickname":"original","gender":"FEMALE","height":165.5,"weight":60.2,
        "birthDate":"1995-05-10","status":"ACTIVE","provider":"LOCAL"}"""
    private fun show(small: Boolean = false, patch: (String) -> ApiResponse): MyProfileViewModel {
        val t = object : UserApiTransport {
            override fun getMe(token: String) = ApiResponse(200, body)
            override fun patchMe(token: String, body: String): ApiResponse {
                assertEquals("test-access", token)
                return patch(body)
            }
        }
        val graph = AppIntegrationViewModel("https://example.test", userTransport = t)
        graph.session.activate(TokenResponse("test-access", "test-refresh", "Bearer"))
        val vm = ViewModelProvider(store, graph.myProfileFactory)[MyProfileViewModel::class.java]
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (small) 2f else 1f)) {
                ConnectedMyScreen(vm, {}, {}, if (small) Modifier.width(320.dp).height(500.dp) else Modifier, {})
            }
        } }
        compose.waitUntil(5000) { vm.state.value.status == MyProfileStatus.CONTENT }
        compose.onNodeWithTag("my_menu_user").performScrollTo().assertIsEnabled().performClick()
        return vm
    }
    @After fun clear() { compose.runOnIdle { store.clear() } }
    @Test fun editsAllFieldsAndUsesActualServerResponse() {
        var sent = ""
        val vm = show { sent = it; ApiResponse(200, body.replace("original", "server-confirmed")) }
        compose.onNodeWithTag("profile_edit_email").assertTextEquals("actual@example.test")
        compose.onNodeWithTag("profile_edit_nickname").assertTextContains("original").performTextReplacement("draft")
        compose.onNodeWithTag("profile_gender_NONE").performScrollTo().performClick()
        compose.onNodeWithTag("profile_edit_height").performScrollTo().performTextReplacement("180")
        compose.onNodeWithTag("profile_edit_weight").performScrollTo().performTextReplacement("70")
        compose.onNodeWithTag("profile_edit_birth").performScrollTo().performTextReplacement("20000229")
        compose.onNodeWithTag("profile_edit_save").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.edit == null }
        compose.onNodeWithText("server-confirmed").assertExists()
        val obj = com.google.gson.JsonParser.parseString(sent).asJsonObject
        assertEquals(5, obj.size()); assertEquals("NONE", obj["gender"].asString)
        compose.onNodeWithTag("my_menu_body").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("my_logout").performScrollTo().assertIsNotEnabled()
    }
    @Test fun cancelDoesNotPatch() {
        val calls = AtomicInteger()
        show { calls.incrementAndGet(); ApiResponse(200, body) }
        compose.onNodeWithTag("profile_edit_nickname").performTextReplacement("unsaved")
        compose.onNodeWithTag("profile_edit_cancel").performScrollTo().performClick()
        compose.onNodeWithText("original").assertExists()
        assertEquals(0, calls.get())
    }
    @Test fun bodyMenuSavesProfileAndGoalAndSettingsMenusOpenRealControls() {
        var sent = ""
        val vm = show { sent = it; ApiResponse(200, body.replace("165.5", "180.0")) }
        compose.onNodeWithTag("profile_edit_cancel").performScrollTo().performClick()
        compose.onNodeWithTag("my_menu_body").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithTag("profile_edit_nickname").assertDoesNotExist()
        compose.onNodeWithTag("profile_edit_birth").performScrollTo().assertTextContains("19950510")
        compose.onNodeWithTag("profile_edit_height").performScrollTo().performTextReplacement("180")
        compose.onNodeWithTag("profile_edit_save").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.edit == null }
        val obj = com.google.gson.JsonParser.parseString(sent).asJsonObject
        assertEquals(setOf("height"), obj.keySet()); assertEquals(180.0, obj["height"].asDouble, 0.0)
        compose.onNodeWithTag("my_menu_goal").performScrollTo().performClick()
        compose.onNodeWithTag("goal_repetitions").assertExists()
        compose.onNodeWithText("‹ 내 정보로").performScrollTo().performClick()
        compose.onNodeWithTag("my_menu_settings").performScrollTo().performClick()
        compose.onNodeWithTag("setting_countdown").assertExists()
        compose.onNodeWithTag("setting_voice_test").performScrollTo().assertExists()
    }
    @Test fun failureRetainsInputAndRetrySucceeds() {
        val calls = AtomicInteger()
        val vm = show { if (calls.incrementAndGet() == 1) ApiResponse(400, "") else ApiResponse(200, body) }
        compose.onNodeWithTag("profile_edit_nickname").performTextReplacement("draft")
        compose.onNodeWithTag("profile_edit_save").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.edit?.problem != null }
        compose.onNodeWithTag("profile_edit_error").performScrollTo().assertExists()
        compose.onNodeWithTag("profile_edit_nickname").performScrollTo().assertTextContains("draft")
        compose.onNodeWithTag("profile_edit_save").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.edit == null }
        assertEquals(2, calls.get())
    }
    @Test fun savingShowsProgressAndBlocksDuplicateAndCancel() {
        val release = CountDownLatch(1); val started = CountDownLatch(1)
        val calls = AtomicInteger()
        try {
            val vm = show { calls.incrementAndGet(); started.countDown(); check(release.await(10, TimeUnit.SECONDS)); ApiResponse(200, body) }
            compose.onNodeWithTag("profile_edit_nickname").performTextReplacement("draft")
            compose.onNodeWithTag("profile_edit_save").performScrollTo().performClick()
            assertTrue(started.await(5, TimeUnit.SECONDS))
            compose.onNodeWithTag("profile_edit_saving").assertExists()
            compose.onNodeWithTag("profile_edit_save").assertIsNotEnabled()
            compose.onNodeWithTag("profile_edit_cancel").performScrollTo().assertIsNotEnabled()
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("my_profile_edit").assertExists()
            assertEquals(1, calls.get())
            release.countDown(); compose.waitUntil(5000) { vm.state.value.edit == null }
        } finally { release.countDown() }
    }
    @Test fun smallScreenLargeFontKeepsInputsAndActionsReachable() {
        show(small = true) { error("no save expected") }
        listOf("nickname", "height", "weight", "birth", "save", "cancel").forEach {
            compose.onNodeWithTag("profile_edit_" + it).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("my_bottom_bar").assertIsDisplayed()
    }
    @Test fun androidHttpsConnectionSupportsPatchWithoutMethodOverride() {
        val connection = URL("https://example.test/api/v1/users/me").openConnection() as HttpsURLConnection
        try { connection.requestMethod = "PATCH"; assertEquals("PATCH", connection.requestMethod) }
        finally { connection.disconnect() }
    }
    @Test fun backCancelsWithoutSendingPatch() {
        val calls = AtomicInteger()
        show { calls.incrementAndGet(); ApiResponse(200, body) }
        compose.onNodeWithTag("profile_edit_nickname").performTextReplacement("unsaved")
        // Close the input method first; the next Back is the editor's Back contract.
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithTag("my_profile_email").assertExists()
        assertEquals(0, calls.get())
    }
    @Test fun unchangedSaveReturnsWithoutPatch() {
        val calls = AtomicInteger()
        show { calls.incrementAndGet(); ApiResponse(200, body) }
        compose.onNodeWithTag("profile_edit_save").performScrollTo().performClick()
        compose.onNodeWithTag("my_profile_email").assertExists()
        assertEquals(0, calls.get())
    }
    @Test fun invalidDateShowsLocalErrorWithoutPatch() {
        val calls = AtomicInteger()
        show { calls.incrementAndGet(); ApiResponse(200, body) }
        compose.onNodeWithTag("profile_edit_birth").performScrollTo().performTextReplacement("2025-02-29")
        compose.onNodeWithTag("profile_edit_save").performScrollTo().performClick()
        compose.onNodeWithTag("profile_edit_error").performScrollTo().assertTextContains("유효한 날짜", substring = true)
        assertEquals(0, calls.get())
    }
}
