package com.scare.app.presentation.records

import com.scare.app.data.repository.RecordSaveResult

/** Presentation of server persistence only; never a workout/session lifecycle. */
enum class CompletedRecordSaveStatus {
    UNAVAILABLE, READY, SAVING, SAVED, REJECTED, OUTCOME_UNKNOWN,
    AUTH_REQUIRED, AUTH_CONTEXT_CHANGED, CONFLICT, INVALID_SUMMARY
}
data class CompletedRecordSaveUiState(val status: CompletedRecordSaveStatus) {
    val canRetry: Boolean get() = status in setOf(
        CompletedRecordSaveStatus.READY, CompletedRecordSaveStatus.REJECTED, CompletedRecordSaveStatus.AUTH_REQUIRED,
        CompletedRecordSaveStatus.OUTCOME_UNKNOWN)
}

internal fun completedRecordSaveUiState(available: Boolean, inFlight: Boolean,
    result: RecordSaveResult?): CompletedRecordSaveUiState {
    val status = when {
        !available -> CompletedRecordSaveStatus.UNAVAILABLE
        inFlight -> CompletedRecordSaveStatus.SAVING
        else -> when (result) {
            null -> CompletedRecordSaveStatus.READY
            is RecordSaveResult.Saved -> CompletedRecordSaveStatus.SAVED
            is RecordSaveResult.OutcomeUnknown -> CompletedRecordSaveStatus.OUTCOME_UNKNOWN
            is RecordSaveResult.ConfirmedRejected ->
                if (result.code.startsWith("AUTH_") || result.code == "USER_WITHDRAWN")
                    CompletedRecordSaveStatus.AUTH_REQUIRED else CompletedRecordSaveStatus.REJECTED
            RecordSaveResult.Unauthenticated -> CompletedRecordSaveStatus.AUTH_REQUIRED
            RecordSaveResult.AuthContextChanged -> CompletedRecordSaveStatus.AUTH_CONTEXT_CHANGED
            RecordSaveResult.IdempotencyConflict, RecordSaveResult.LocalPayloadConflict ->
                CompletedRecordSaveStatus.CONFLICT
            RecordSaveResult.InvalidSummary -> CompletedRecordSaveStatus.INVALID_SUMMARY
        }
    }
    return CompletedRecordSaveUiState(status)
}
