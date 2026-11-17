package com.scare.app.ui.auth

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.scare.app.MainActivity
import com.scare.app.data.remote.TokenResponse
import com.scare.app.presentation.auth.*
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AppActivityIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun realActivityStartsAtAuthAndRetainsGraphOnRecreation() {
        compose.onNodeWithTag("auth_login").assertExists()
        compose.onNodeWithTag("home_content").assertDoesNotExist()
        lateinit var owner: AppIntegrationViewModel
        lateinit var auth: AuthViewModel
        compose.activityRule.scenario.onActivity {
            owner = ViewModelProvider(it)[AppIntegrationViewModel::class.java]
            auth = ViewModelProvider(it)[AuthViewModel::class.java]
            assertNull(ViewModelProvider(it)[ExerciseNavigationViewModel::class.java].sessionEntry)
        }
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity {
            val retained = ViewModelProvider(it)[AppIntegrationViewModel::class.java]
            assertSame(owner, retained)
            assertSame(owner.authRepository, retained.authRepository)
            assertSame(owner.recordRepository, retained.recordRepository)
            assertSame(owner.persistence, retained.persistence)
            assertSame(auth, ViewModelProvider(it)[AuthViewModel::class.java])
            assertFalse(retained.session.isAuthenticated.value)
        }
        compose.onNodeWithTag("auth_login").assertExists()
    }
    @Test fun inMemoryAuthenticatedGateSurvivesActualActivityRecreation() {
        lateinit var owner: AppIntegrationViewModel
        compose.activityRule.scenario.onActivity {
            owner = ViewModelProvider(it)[AppIntegrationViewModel::class.java]
            // Test-only activation; no public UI success event is introduced.
            owner.session.activate(TokenResponse("activity-test-T", "activity-test-R", "Bearer"))
        }
        compose.onNodeWithTag("home_content").assertExists()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("home_content").assertExists()
        compose.onNodeWithTag("auth_login").assertDoesNotExist()
        compose.activityRule.scenario.onActivity {
            assertSame(owner.session, ViewModelProvider(it)[AppIntegrationViewModel::class.java].session)
        }
    }
    @Test fun signupEmailAndVerificationContextStayAlignedAfterRecreation() {
        compose.activityRule.scenario.onActivity {
            val auth = ViewModelProvider(it)[AuthViewModel::class.java]
            auth.navigate(AuthDestination.SIGNUP)
            auth.emailChanged("recreation@example.test")
        }
        fun assertEmail() = assertEquals("recreation@example.test",
            compose.onNodeWithTag("auth_signup_email").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
        assertEmail()
        compose.activityRule.scenario.recreate()
        assertEmail()
        assertEquals("", compose.onNodeWithTag("auth_signup_password").fetchSemanticsNode().config[SemanticsProperties.InputText].text)
    }
}
