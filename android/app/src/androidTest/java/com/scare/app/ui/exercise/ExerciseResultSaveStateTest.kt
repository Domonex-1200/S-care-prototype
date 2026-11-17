package com.scare.app.ui.exercise

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.navigation.ExerciseResultSnapshot
import com.scare.app.presentation.records.CompletedRecordSaveStatus
import com.scare.app.presentation.records.CompletedRecordSaveUiState
import com.scare.app.ui.theme.ScareTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ExerciseResultSaveStateTest {
    @get:Rule val compose = createComposeRule()
    private val result = ExerciseResultSnapshot(ExerciseType.SQUAT, 3, 1, 5000)
    @Test fun unknownRetryOnlyInvokesCallbackAndMetricsRemainFrozenThroughSave() {
        val state = mutableStateOf(CompletedRecordSaveUiState(CompletedRecordSaveStatus.OUTCOME_UNKNOWN))
        var retries = 0
        compose.setContent { ScareTheme {
            ExerciseResultScreen(result, onDone = {}, saveState = state.value, onRetrySave = { retries++ })
        } }
        compose.onNodeWithTag("result_record_save_retry").performScrollTo().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
        compose.onNodeWithText("서버 저장 확인 필요").assertExists()
        compose.onNodeWithText("서버 기록 저장 완료").assertDoesNotExist()
        compose.runOnIdle { state.value = CompletedRecordSaveUiState(CompletedRecordSaveStatus.SAVING) }
        compose.onNodeWithText("서버에 기록 저장 중").assertExists()
        compose.onNodeWithTag("result_record_save_retry").assertDoesNotExist()
        compose.runOnIdle { state.value = CompletedRecordSaveUiState(CompletedRecordSaveStatus.SAVED) }
        compose.onNodeWithText("서버 기록 저장 완료").assertExists()
        compose.onNodeWithTag("result_record_save_retry").assertDoesNotExist()
        compose.onNodeWithTag("result_repetitions").assertExists()
        compose.runOnIdle { assertEquals(3, result.totalRepetitions); assertEquals(5000L, result.durationMs) }
    }
    @Test fun unavailableAuthAndConflictNeverExposeRetryOrSavedClaim() {
        val state = mutableStateOf(CompletedRecordSaveUiState(CompletedRecordSaveStatus.UNAVAILABLE))
        compose.setContent { ScareTheme {
            ExerciseResultScreen(result, onDone = {}, saveState = state.value, onRetrySave = { error("Must not retry") })
        } }
        listOf(CompletedRecordSaveStatus.UNAVAILABLE, CompletedRecordSaveStatus.AUTH_REQUIRED,
            CompletedRecordSaveStatus.AUTH_CONTEXT_CHANGED, CompletedRecordSaveStatus.CONFLICT,
            CompletedRecordSaveStatus.INVALID_SUMMARY).forEach { status ->
            compose.runOnIdle { state.value = CompletedRecordSaveUiState(status) }
            compose.onNodeWithTag("result_record_save").assertExists()
            compose.onNodeWithTag("result_record_save_retry").assertDoesNotExist()
            compose.onNodeWithText("서버 기록 저장 완료").assertDoesNotExist()
        }
    }
    @Test fun rejectedSaveHasManualRetryAndLocalDoneStillWorks() {
        var retry = 0
        var done = 0
        compose.setContent { ScareTheme {
            ExerciseResultScreen(result, onDone = { done++ },
                saveState = CompletedRecordSaveUiState(CompletedRecordSaveStatus.REJECTED),
                onRetrySave = { retry++ })
        } }
        compose.onNodeWithText("기록 저장 실패").assertExists()
        compose.onNodeWithTag("result_record_save_retry").performScrollTo().performClick()
        compose.onNodeWithTag("exercise_result_done").performClick()
        compose.runOnIdle { assertEquals(1, retry); assertEquals(1, done) }
    }
}
