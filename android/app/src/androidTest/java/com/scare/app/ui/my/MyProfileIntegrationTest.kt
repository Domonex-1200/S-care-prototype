package com.scare.app.ui.my

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.data.remote.*
import com.scare.app.presentation.auth.AppIntegrationViewModel
import com.scare.app.presentation.my.*
import com.scare.app.presentation.navigation.*
import com.scare.app.ui.ScareApp
import com.scare.app.ui.theme.ScareTheme
import org.junit.Assert.*
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MyProfileIntegrationTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()
    private val body = """{"id":1,"email":"actual@example.test","role":"ROLE_USER",
        "createdAt":"2026-11-01T00:00:00Z","updatedAt":"2026-11-02T00:00:00Z",
        "nickname":"서버 닉네임","gender":null,"height":165.5,"weight":null,
        "birthDate":null,"status":"ACTIVE","provider":"LOCAL"}"""
    private fun owner(transport: UserApiTransport) = AppIntegrationViewModel("https://example.test", userTransport = transport).also {
        it.session.activate(TokenResponse("profile-UI-A", "profile-refresh-A", "Bearer"))
    }
    private fun model(owner: AppIntegrationViewModel) =
        ViewModelProvider(store, owner.myProfileFactory)[MyProfileViewModel::class.java]
    private fun show(vm: MyProfileViewModel, small: Boolean = false) {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (small) 2f else 1f)) {
                ConnectedMyScreen(vm, {}, {}, if (small) Modifier.width(320.dp).height(500.dp) else Modifier,
                    onOpenRecords = {})
            }
        } }
    }
    private fun settled(vm: MyProfileViewModel) = compose.waitUntil(5000) { vm.state.value.status != MyProfileStatus.LOADING }
    @After fun clear() { compose.runOnIdle { store.clear() } }

    @Test fun displaysActualEmailNicknameAndOnlyProvidedBodyData() {
        val vm = model(owner(UserApiTransport { ApiResponse(200, body) }))
        show(vm); settled(vm)
        compose.onNodeWithText("actual@example.test").assertExists()
        compose.onNodeWithText("서버 닉네임").assertExists()
        compose.onNodeWithText("키: 165.5 cm").assertExists()
        compose.onNodeWithText("몸무게: 미입력").assertExists()
        compose.onNodeWithText("생년월일: 미입력").assertExists()
        compose.onNodeWithText("개인 데이터는 로그인 이후 연결될 예정입니다.").assertDoesNotExist()
        compose.onNodeWithTag("my_bottom_bar").assertExists()
        compose.onNodeWithTag("my_menu_user").performScrollTo().assertIsEnabled()
        listOf("body", "goal", "settings").forEach {
            compose.onNodeWithTag("my_menu_" + it).performScrollTo().assertIsNotEnabled()
        }
        compose.onNodeWithTag("my_logout").performScrollTo().assertIsNotEnabled()
    }
    @Test fun nullNicknameIsMissingRatherThanInvented() {
        val vm = model(owner(UserApiTransport { ApiResponse(200, body.replace("\"서버 닉네임\"", "null")) }))
        show(vm); settled(vm)
        compose.onNodeWithText("닉네임 미입력").assertExists()
        compose.onNodeWithText("actual@example.test").assertExists()
    }
    @Test fun loadingErrorAndRetryAreSeparateFromMissingFields() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val vm = model(owner(UserApiTransport {
            if (calls.incrementAndGet() == 1) {
                entered.countDown(); check(release.await(10, TimeUnit.SECONDS)); ApiResponse(500, "")
            } else ApiResponse(200, body)
        }))
        show(vm)
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        compose.onNodeWithTag("my_profile_loading").assertExists()
        compose.onNodeWithTag("my_profile_email").assertDoesNotExist()
        release.countDown(); settled(vm)
        compose.onNodeWithTag("my_profile_error").assertExists()
        compose.onNodeWithTag("my_profile_retry").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.status == MyProfileStatus.CONTENT }
        compose.onNodeWithText("actual@example.test").assertExists()
        assertEquals(2, calls.get())
    }
    @Test fun unauthorizedDoesNotExposeAnonymousOrCachedPersonalData() {
        val vm = model(owner(UserApiTransport { ApiResponse(401, "") }))
        show(vm); settled(vm)
        compose.onNodeWithTag("my_profile_unauthenticated").assertExists()
        compose.onNodeWithTag("my_profile_email").assertDoesNotExist()
        compose.onNodeWithText("닉네임 미입력").assertDoesNotExist()
    }
    @Test fun changedAuthContextHidesOldUserWhileNewProfileIsPending() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val owner = owner(UserApiTransport {
            if (it == "profile-UI-B") {
                entered.countDown(); check(release.await(10, TimeUnit.SECONDS))
                ApiResponse(200, body.replace("actual@example.test", "other@example.test").replace("서버 닉네임", "다른 닉네임"))
            } else ApiResponse(200, body)
        })
        val vm = model(owner)
        show(vm); settled(vm)
        compose.onNodeWithText("actual@example.test").assertExists()
        compose.runOnIdle { owner.session.activate(TokenResponse("profile-UI-B", "profile-refresh-B", "Bearer")) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        compose.onNodeWithText("actual@example.test").assertDoesNotExist()
        compose.onNodeWithText("서버 닉네임").assertDoesNotExist()
        compose.onNodeWithTag("my_profile_loading").assertExists()
        release.countDown()
        compose.waitUntil(5000) { vm.state.value.profile?.email == "other@example.test" }
        compose.onNodeWithText("other@example.test").assertExists()
    }
    @Test fun smallScreenAndLargeFontKeepProfileMenusAndTabsReachable() {
        val vm = model(owner(UserApiTransport { ApiResponse(200, body) }))
        show(vm, small = true); settled(vm)
        listOf("my_profile_email", "my_profile_nickname", "my_profile_refresh", "my_menu_user", "my_menu_body", "my_logout").forEach {
            compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("my_bottom_bar").assertIsDisplayed()
    }
    @Test fun productionMyTabRefreshesWithoutAnyExerciseOrCameraOwnership() {
        val calls = AtomicInteger()
        val owner = owner(UserApiTransport {
            assertEquals("profile-UI-A", it); calls.incrementAndGet(); ApiResponse(200, body)
        })
        val vm = model(owner)
        val app = AppNavigationViewModel()
        val core = ExerciseNavigationViewModel()
        compose.setContent { ScareTheme {
            ScareApp(app, core, factoryProvider = { error("My must not create exercise owners") },
                cameraContent = { _, _, _ -> error("My must not create camera") }, myProfileViewModel = vm)
        } }
        compose.onNodeWithText("마이").performClick()
        compose.waitUntil(5000) { vm.state.value.status == MyProfileStatus.CONTENT }
        compose.onNodeWithTag("my_profile_email").assertTextEquals("actual@example.test")
        compose.runOnIdle { assertNull(core.sessionEntry); assertEquals(1, calls.get()) }
        compose.onNodeWithText("홈").performClick()
        compose.onNodeWithText("마이").performClick()
        compose.waitUntil(5000) { calls.get() == 2 && vm.state.value.status == MyProfileStatus.CONTENT }
        compose.runOnIdle { assertNull(core.sessionEntry) }
    }
}
