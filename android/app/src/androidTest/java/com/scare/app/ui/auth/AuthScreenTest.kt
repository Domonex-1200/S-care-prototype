package com.scare.app.ui.auth

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.navigation.ExerciseDestination
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.ui.exercise.ExerciseApp
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AuthScreenTest {
    @get:Rule val compose = createComposeRule()
    private fun masked(tag: String, expected: Boolean) {
        val config = compose.onNodeWithTag(tag).fetchSemanticsNode().config
        val raw = config[SemanticsProperties.InputText].text
        val displayed = config[SemanticsProperties.EditableText].text
        assertTrue(raw.isNotEmpty())
        assertEquals(if (expected) "\u2022".repeat(raw.length) else raw, displayed)
    }
    // Normal viewports pin the footer; compact/IME viewports put it in the scroll container.
    private fun reach(tag: String): SemanticsNodeInteraction {
        val node = compose.onNodeWithTag(tag)
        if (!node.isDisplayed()) node.performScrollTo()
        return node
    }
    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
    @Test fun splashIsStaticBrandingWithThreeDecorativeSegmentsAndNoMockStatusBar() {
        compose.setContent { ScareTheme { SplashScreen() } }
        listOf("S-CARE", "MOVE BETTER. TRAIN SMARTER.", "운동을 더 정확하게, 성장의 순간을 더 선명하게").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        repeat(3) { compose.onNodeWithTag("auth_splash_segment_$it", useUnmergedTree = true).assertExists() }
        compose.onNodeWithText("9:41").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(10000)
        compose.onNodeWithTag("auth_splash").assertExists()
        compose.onNodeWithTag("auth_login").assertDoesNotExist()
        capture("splash-device.png")
    }
    @Test fun loginMasksPasswordTogglesAndSubmitsExactLocalValuesOnceWithoutPolicyAssumptions() {
        val submissions = mutableListOf<Pair<String, String>>()
        var signup = 0
        compose.setContent { ScareTheme { LoginScreen({ e, p -> submissions.add(e to p) }, { signup++ }) } }
        compose.onNodeWithText("다시 만나 반가워요").assertExists()
        compose.onNodeWithText("이메일과 비밀번호로 로그인해 주세요.").assertExists()
        capture("login-device.png")
        compose.onNodeWithTag("auth_login_email").performScrollTo().performTextInput("draft@example.com")
        compose.onNodeWithTag("auth_login_password").performScrollTo().performTextInput("x")
        masked("auth_login_password", true)
        compose.onNodeWithTag("auth_login_password_visibility").assertHeightIsAtLeast(48.dp)
            .assertContentDescriptionEquals("비밀번호 표시").performClick()
        masked("auth_login_password", false)
        compose.onNodeWithTag("auth_login_password_visibility").assertContentDescriptionEquals("비밀번호 숨기기").performClick()
        masked("auth_login_password", true)
        compose.onNodeWithTag("auth_login_password").performImeAction()
        compose.runOnIdle { assertTrue(submissions.isEmpty()) }
        reach("auth_login_submit").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("auth_login").assertExists()
        reach("auth_signup_link").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(listOf("draft@example.com" to "x"), submissions); assertEquals(1, signup) }
    }
    @Test fun signupHasIndependentPasswordTogglesAndDoesNotTreatSubmitAsSuccessOrNavigation() {
        val submissions = mutableListOf<Triple<String, String, String>>()
        var login = 0
        var back = 0
        compose.setContent { ScareTheme { SignupScreen({ e, p, c -> submissions.add(Triple(e, p, c)) }, { login++ }, { back++ }) } }
        compose.onNodeWithText("새로운 운동 여정을 시작해 보세요").assertExists()
        compose.onNodeWithText("이메일 인증을 완료한 후 가입할 수 있어요.").assertExists()
        capture("signup-device.png")
        compose.onNodeWithTag("auth_signup_email").performScrollTo().performTextInput("draft@example.com")
        compose.onNodeWithTag("auth_signup_password").performScrollTo().performTextInput("one")
        compose.onNodeWithTag("auth_signup_confirm").performScrollTo().performTextInput("two")
        masked("auth_signup_password", true); masked("auth_signup_confirm", true)
        compose.onNodeWithTag("auth_signup_password_visibility").performScrollTo().performClick()
        masked("auth_signup_password", false); masked("auth_signup_confirm", true)
        compose.onNodeWithTag("auth_signup_confirm_visibility").performScrollTo().performClick()
        masked("auth_signup_confirm", false)
        compose.onNodeWithTag("auth_signup_confirm_visibility").performClick()
        masked("auth_signup_confirm", true)
        compose.onNodeWithTag("auth_signup_confirm").performImeAction()
        reach("auth_signup_submit").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("auth_signup").assertExists()
        compose.runOnIdle { assertEquals(listOf(Triple("draft@example.com", "one", "two")), submissions); assertEquals(0, login); assertEquals(0, back) }
        reach("auth_login_link").performClick()
        compose.onNodeWithTag("auth_signup_back").performScrollTo().assertContentDescriptionEquals("로그인으로 돌아가기").performClick()
        Espresso.pressBack()
        compose.runOnIdle { assertEquals(1, login); assertEquals(2, back) }
    }
    @Test fun explicitPresentationLinksSwitchFormsAndDisposalClearsCredentials() {
        compose.setContent { ScareTheme {
            var signup by remember { mutableStateOf(false) }
            if (signup) SignupScreen({ _, _, _ -> }, { signup = false }, { signup = false })
            else LoginScreen({ _, _ -> }, { signup = true })
        } }
        compose.onNodeWithTag("auth_login_email").performTextInput("temporary@example.com")
        reach("auth_signup_link").performClick()
        compose.onNodeWithTag("auth_signup").assertExists()
        reach("auth_login_link").performClick()
        assertEquals("", compose.onNodeWithTag("auth_login_email").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
    @Test fun authCallbacksDoNotMutateExerciseNavigationOrCreateWorkoutOwnersAndCameras() {
        val n = ExerciseNavigationViewModel()
        n.selectHomeExercise(ExerciseType.SQUAT)
        var owners = 0
        var cameras = 0
        var login = 0
        var signup = 0
        compose.setContent { ScareTheme { Box {
            ExerciseApp(n, factoryProvider = {
                owners++
                object : ViewModelProvider.Factory {
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = error("Unexpected workout owner")
                }
            }, cameraContent = { _, _, _ -> cameras++ })
            var showSignup by remember { mutableStateOf(false) }
            if (showSignup) SignupScreen({ _, _, _ -> signup++ }, { showSignup = false }, { showSignup = false })
            else LoginScreen({ _, _ -> login++ }, { showSignup = true })
        } } }
        reach("auth_login_submit").performClick()
        reach("auth_signup_link").performClick()
        reach("auth_signup_submit").performClick()
        compose.runOnIdle {
            assertEquals(1, login); assertEquals(1, signup)
            assertEquals(ExerciseDestination.DETAIL, n.destination)
            assertNull(n.sessionEntry); assertNull(n.result); assertEquals(0, owners); assertEquals(0, cameras)
            ViewModelStore().also { it.put("navigation", n); it.clear() }
        }
    }
    @Test fun compactLoginAtDoubleFontKeepsInputsAndFooterReachable() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                LoginScreen({ _, _ -> }, {}, Modifier.width(320.dp).height(500.dp))
            }
        } }
        listOf("auth_login_email", "auth_login_password", "auth_login_submit", "auth_signup_link").forEach {
            compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        capture("login-large-font.png")
    }
    @Test fun compactSignupAtDoubleFontKeepsAllFieldsAndFooterReachable() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                SignupScreen({ _, _, _ -> }, {}, {}, Modifier.width(320.dp).height(500.dp))
            }
        } }
        listOf("auth_signup_back", "auth_signup_email", "auth_signup_password", "auth_signup_confirm", "auth_signup_submit", "auth_login_link").forEach {
            compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        capture("signup-large-font.png")
    }
    @Test fun keyboardNextMovesFocusAndDoneDoesNotSubmit() {
        var submissions = 0
        compose.setContent { ScareTheme { SignupScreen({ _, _, _ -> submissions++ }, {}, {}) } }
        compose.onNodeWithTag("auth_signup_email").performScrollTo().performClick().performTextInput("draft@example.com")
        compose.onNodeWithTag("auth_signup_email").performImeAction()
        compose.onNodeWithTag("auth_signup_password").assertIsFocused().performTextInput("secret")
        compose.onNodeWithTag("auth_signup_password").performImeAction()
        compose.onNodeWithTag("auth_signup_confirm").assertIsFocused().performTextInput("secret")
        compose.onNodeWithTag("auth_signup_confirm").performImeAction()
        compose.runOnIdle { assertEquals(0, submissions) }
        reach("auth_signup_submit").assertIsDisplayed()
    }
}
