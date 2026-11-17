package com.scare.app.presentation.records

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.mapper.StoredExerciseRecord
import com.scare.app.data.repository.RecordSaveResult
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class CompletedRecordSaveUiStateTest {
    private val saved = RecordSaveResult.Saved(StoredExerciseRecord(1, ExerciseType.SQUAT,
        Instant.EPOCH, Instant.EPOCH, 0, 3, null, null, emptyList(), Instant.EPOCH))
    @Test fun `absent adapter cannot advertise saving or saved`() {
        assertEquals(CompletedRecordSaveStatus.UNAVAILABLE, completedRecordSaveUiState(false, true, saved).status)
        assertFalse(completedRecordSaveUiState(false, false, null).canRetry)
    }
    @Test fun `pending request blocks duplicate retry even with old result`() {
        val state = completedRecordSaveUiState(true, true, RecordSaveResult.OutcomeUnknown())
        assertEquals(CompletedRecordSaveStatus.SAVING, state.status)
        assertFalse(state.canRetry)
    }
    @Test fun `only verified saved result displays saved`() {
        val state = completedRecordSaveUiState(true, false, saved)
        assertEquals(CompletedRecordSaveStatus.SAVED, state.status)
        assertFalse(state.canRetry)
        assertEquals(CompletedRecordSaveStatus.READY, completedRecordSaveUiState(true, false, null).status)
    }
    @Test fun `unknown outcome permits reconciliation without claiming failed or saved`() {
        val state = completedRecordSaveUiState(true, false, RecordSaveResult.OutcomeUnknown())
        assertEquals(CompletedRecordSaveStatus.OUTCOME_UNKNOWN, state.status)
        assertTrue(state.canRetry)
    }
    @Test fun `explicit validation rejection permits manual retry`() {
        val state = completedRecordSaveUiState(true, false, RecordSaveResult.ConfirmedRejected("VALIDATION_ERROR"))
        assertEquals(CompletedRecordSaveStatus.REJECTED, state.status)
        assertTrue(state.canRetry)
    }
    @Test fun `authentication failures retain a retry path after reauthentication`() {
        listOf(RecordSaveResult.Unauthenticated, RecordSaveResult.ConfirmedRejected("AUTH_TOKEN_EXPIRED"),
            RecordSaveResult.ConfirmedRejected("USER_WITHDRAWN")).forEach {
            val state = completedRecordSaveUiState(true, false, it)
            assertEquals(CompletedRecordSaveStatus.AUTH_REQUIRED, state.status)
            assertTrue(state.canRetry)
        }
    }
    @Test fun `conflicts invalid summary and account change block retry`() {
        listOf(RecordSaveResult.IdempotencyConflict, RecordSaveResult.LocalPayloadConflict,
            RecordSaveResult.InvalidSummary, RecordSaveResult.AuthContextChanged).forEach {
            val state = completedRecordSaveUiState(true, false, it)
            assertFalse(state.canRetry)
            assertNotEquals(CompletedRecordSaveStatus.SAVED, state.status)
        }
    }
}
