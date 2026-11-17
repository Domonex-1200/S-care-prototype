package com.scare.app.ui.records

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso
import com.scare.app.presentation.navigation.AppNavigationViewModel
import com.scare.app.presentation.navigation.ExerciseDestination
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.ui.ScareApp
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.exercise.exerciseViewModelFactory
import com.scare.app.ui.theme.ScareTheme
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RecordsNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val app = AppNavigationViewModel()
    private val core = ExerciseNavigationViewModel()
    private var owners = 0
    private var cameras = 0
    private fun show() = compose.setContent { ScareTheme {
        ScareApp(app, core, factoryProvider = {
            owners++
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T = error("Records must not create exercise owners")
            }
        }, cameraContent = { _, _, _ -> cameras++ })
    } }
    private fun noResources() = compose.runOnIdle {
        assertEquals(0, owners); assertEquals(0, cameras); assertNull(core.sessionEntry); assertNull(core.result)
    }
    @After fun cleanup() { compose.runOnIdle {
        ViewModelStore().also { it.put("core", core); it.put("app", app); it.clear() }
    } }
    @Test fun activeSessionCannotBeHiddenOrReplacedByRecordsRootNavigation() {
        core.openExerciseSelection(); core.selectExercise(ExerciseType.SQUAT)
        core.continueFromDetail(); core.startRepetitionSession()
        val original = core.sessionEntry
        compose.setContent { ScareTheme {
            ScareApp(app, core, factoryProvider = { entry ->
                owners++
                exerciseViewModelFactory(entry)
            }, cameraContent = { _, _, _ -> cameras++ })
        } }
        compose.onNodeWithTag("records_empty").assertDoesNotExist()
        compose.onNodeWithTag("records_bottom_bar").assertDoesNotExist()
        compose.runOnIdle {
            assertFalse(app.openRecords(core))
            assertFalse(app.openCoreRoot(core, ExerciseDestination.HOME))
            assertSame(original, core.sessionEntry)
            assertEquals(ExerciseDestination.SESSION, core.destination)
            assertEquals(1, owners); assertTrue(cameras > 0)
        }
        compose.onNodeWithTag("records_empty").assertDoesNotExist()
    }
    @Test fun productionEmptyAndEveryRootRoundTripEnableAiWithoutExerciseResources() {
        show()
        compose.onNodeWithText("홈").assertIsSelected()
        listOf("홈", "운동", "마이").forEach { label ->
            compose.onNodeWithText("기록").assertIsEnabled().performClick().assertIsSelected()
            compose.onNodeWithText("아직 운동 기록이 없어요").assertIsDisplayed()
            compose.onNodeWithTag("scare_tab_AiCoach").assertIsEnabled().performClick().assertIsSelected()
            compose.onNodeWithTag("ai_coach_title").assertIsDisplayed()
            compose.onNodeWithText("기록").performClick().assertIsSelected()
            compose.onNodeWithTag("records_calendar").assertDoesNotExist()
            compose.onNodeWithText("30회").assertDoesNotExist()
            noResources()
            compose.onNodeWithText(label).performClick().assertIsSelected()
            compose.onNodeWithText("기록").assertIsEnabled()
            noResources()
        }
        // The previous loop leaves My: verify the third incoming root path too.
        compose.onNodeWithText("기록").performClick()
        compose.onNodeWithText("기록").performClick().assertIsSelected()
        noResources()
    }
    @Test fun emptyCtaOpensSelectionAndRecordsSystemBackReturnsHome() {
        show()
        compose.onNodeWithText("기록").performClick()
        compose.onNodeWithTag("records_start").performScrollTo().performClick()
        compose.onNodeWithText("운동").assertIsSelected()
        noResources()
        compose.onNodeWithText("기록").performClick()
        Espresso.pressBack()
        compose.onNodeWithText("홈").assertIsSelected()
        noResources()
    }
    @Test fun populatedHostDetailAndWeeklySystemBackReturnToCalendarWithoutBottomBarInChildren() {
        var selectedDate = mutableStateOf(RecordsTestFixture.date)
        compose.setContent { ScareTheme {
            RecordsRootScreen({}, {}, {}, calendar = RecordsTestFixture.calendar(selectedDate.value),
                weekly = RecordsTestFixture.weekly(), onDateSelected = { selectedDate.value = it })
        } }
        compose.onNodeWithTag("record_card_squat").performScrollTo().performClick()
        compose.onNodeWithTag("records_detail").assertExists()
        compose.onNodeWithTag("records_bottom_bar").assertDoesNotExist()
        Espresso.pressBack()
        compose.onNodeWithTag("records_calendar").assertExists()
        compose.onNodeWithTag("records_open_weekly").performScrollTo().performClick()
        compose.onNodeWithTag("records_weekly").assertExists()
        compose.onNodeWithTag("records_bottom_bar").assertDoesNotExist()
        Espresso.pressBack()
        compose.onNodeWithTag("records_calendar").assertExists()
        compose.onNodeWithTag("records_date_2026-10-30").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("record_card_squat").assertDoesNotExist()
    }
}
