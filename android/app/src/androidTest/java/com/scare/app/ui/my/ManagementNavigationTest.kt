package com.scare.app.ui.my

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.data.remote.ApiResponse
import com.scare.app.data.remote.TokenResponse
import com.scare.app.data.remote.UserApiTransport
import com.scare.app.presentation.auth.AppIntegrationViewModel
import com.scare.app.presentation.my.MyProfileStatus
import com.scare.app.presentation.my.MyProfileViewModel
import com.scare.app.presentation.navigation.AppNavigationViewModel
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.ui.ScareApp
import com.scare.app.ui.theme.ScareTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test

class ManagementNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val store = ViewModelStore()

    @After fun closeStore() { compose.runOnIdle { store.clear() } }

    @Test fun allThreeManagementFeaturesOpenDirectlyFromTheExerciseTab() {
        val server = object : UserApiTransport {
            override fun getMe(token: String) = ApiResponse(200, """{"id":5566,"email":"manage@example.test",
                "role":"ROLE_USER","createdAt":"2026-11-01T00:00:00Z","updatedAt":"2026-11-01T00:00:00Z",
                "status":"ACTIVE","provider":"LOCAL","height":175.0}""")
            override fun bodyMeasurements(method: String, suffix: String, token: String, body: String?) =
                ApiResponse(200, "[]")
            override fun mealDiary(method: String, suffix: String, token: String, body: String?) =
                ApiResponse(200, """{"revision":0,"diary":{"goal":"MAINTENANCE","excluded":[],"entries":[],"completeDays":[]}}""")
        }
        val app = AppIntegrationViewModel("https://example.test", userTransport = server)
        app.session.activate(TokenResponse("test-access", "test-refresh", "Bearer"))
        val profile = ViewModelProvider(store, app.myProfileFactory)[MyProfileViewModel::class.java]
        val exercise = ExerciseNavigationViewModel().apply { openExerciseSelection() }
        val navigation = AppNavigationViewModel()
        compose.setContent {
            ScareTheme { ScareApp(navigation, exercise, myProfileViewModel = profile) }
        }
        compose.onNodeWithTag("scare_tab_Management").performClick()
        compose.waitUntil(5000) { profile.state.value.status == MyProfileStatus.CONTENT }
        compose.onNodeWithTag("scare_tab_Management").assertIsSelected()
        compose.onNodeWithText("BODY & NUTRITION").assertIsDisplayed()
        compose.onNodeWithTag("manage_body").assertHeightIsAtLeast(118.dp).performClick()
        compose.onNodeWithText("신체 정보").assertExists()
        compose.onNodeWithText("‹ 뒤로").performClick()
        compose.onNodeWithTag("manage_trend").performClick()
        compose.onNodeWithText("신체 변화").assertExists()
        compose.onNodeWithText("‹ 뒤로").performClick()
        compose.onNodeWithTag("manage_meals").performScrollTo().performClick()
        compose.onNodeWithText("식사 기록").assertExists()
        compose.onNodeWithText("‹ 관리").performClick()
        compose.onNodeWithTag("scare_tab_My").performClick()
        compose.onNodeWithTag("my_menu_body").assertDoesNotExist()
        compose.onNodeWithTag("my_menu_meals").assertDoesNotExist()
    }
}
