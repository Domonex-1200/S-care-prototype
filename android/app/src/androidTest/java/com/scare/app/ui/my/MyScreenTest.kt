package com.scare.app.ui.my

import android.graphics.Bitmap
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.presentation.navigation.ExerciseDestination
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.ui.exercise.ExerciseApp
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MyScreenTest {
    @get:Rule val compose = createComposeRule()
    private val navigation = ExerciseNavigationViewModel()
    private var owners = 0
    private var cameras = 0
    private val menus = listOf("user", "body", "goal", "settings")

    private fun showApp() {
        compose.setContent { ScareTheme {
            ExerciseApp(navigation, Modifier.testTag("my_test_root"), factoryProvider = {
                owners++
                object : ViewModelProvider.Factory {
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = error("Unexpected exercise owner")
                }
            }, cameraContent = { _, _, _ -> cameras++ })
        } }
    }
    @After fun cleanup() {
        compose.runOnIdle { ViewModelStore().also { it.put("navigation", navigation); it.clear() } }
    }
    private fun noResources() {
        compose.runOnIdle {
            assertEquals(0, owners); assertEquals(0, cameras)
            assertNull(navigation.sessionEntry); assertNull(navigation.result)
        }
    }
    @Test fun rootTabsRoundTripAndMyBackReturnsHomeWithoutExerciseResources() {
        showApp()
        compose.onNodeWithText("홈").assertIsSelected()
        repeat(3) {
            compose.onNodeWithText("마이").assertIsEnabled().performClick()
            compose.onNodeWithText("마이").assertIsSelected()
            compose.onNodeWithText("AI 코치").assertIsNotEnabled()
            compose.onNodeWithText("기록").assertIsNotEnabled()
            compose.onNodeWithText("마이").performClick()
            noResources()
            compose.onNodeWithText("운동").performClick()
            compose.onNodeWithText("운동").assertIsSelected()
            compose.onNodeWithText("마이").performClick()
            compose.onNodeWithText("마이페이지").assertExists()
            compose.onNodeWithText("홈").performClick()
            compose.onNodeWithText("홈").assertIsSelected()
            noResources()
        }
        compose.onNodeWithText("마이").performClick()
        Espresso.pressBack()
        compose.onNodeWithText("오늘도 움직일 시간!").assertExists()
        noResources()
    }
    @Test fun anonymousProfileAndAllUnconnectedActionsAreVisibleDisabledAndDoNotNavigate() {
        showApp()
        compose.onNodeWithText("마이").performClick()
        listOf("S-CARE / MY PROFILE", "마이페이지", "내 정보와 운동 목표를 관리하세요",
            "내 프로필", "로그인 후 계정 정보 표시", "개인 데이터는 로그인 이후 연결될 예정입니다.").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        listOf("사용자 정보", "신체 정보", "목표 설정", "앱 설정").forEach { compose.onNodeWithText(it).assertExists() }
        (menus.map { "my_menu_$it" } + "my_logout").forEach {
            compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed().assertIsNotEnabled()
                .assertHeightIsAtLeast(48.dp).performTouchInput { click() }
            compose.runOnIdle { assertEquals(ExerciseDestination.MY, navigation.destination) }
            noResources()
        }
        listOf("기록", "AI 코치").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() }
            compose.runOnIdle { assertEquals(ExerciseDestination.MY, navigation.destination) }
            noResources()
        }
        compose.runOnIdle { assertEquals(ExerciseDestination.MY, navigation.destination) }
        compose.onNodeWithText("9:41").assertDoesNotExist()
        compose.onNodeWithTag("my_profile").performScrollTo()
        screenshot("my-normal.png")
    }
    @Test fun smallViewportLargeFontKeepsEveryMenuAndLogoutAboveFixedBottomBar() {
        var homes = 0
        var exercises = 0
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                MyScreen({ homes++ }, { exercises++ }, Modifier.width(320.dp).height(500.dp).testTag("my_test_root"))
            }
        } }
        compose.onNodeWithTag("my_profile").performScrollTo().assertIsDisplayed()
        val bar = compose.onNodeWithTag("my_bottom_bar").fetchSemanticsNode().boundsInRoot
        (menus.map { "my_menu_$it" } + "my_logout").forEach {
            val node = compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed().assertIsNotEnabled()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.bottom <= bar.top + 1f)
        }
        compose.onNodeWithText("마이").assertIsSelected().assertIsEnabled()
        compose.onNodeWithText("AI 코치").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("기록").assertIsNotEnabled()
        compose.onNodeWithText("홈").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("운동").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, homes); assertEquals(1, exercises) }
        screenshot("my-large-font.png")
    }
    private fun screenshot(name: String) {
        val bitmap = compose.onNodeWithTag("my_test_root").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), name).outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
