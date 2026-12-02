package com.scare.app.data.repository

import com.scare.app.data.mapper.ExerciseRecordMapper
import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.mapper.StoredExerciseRecord
import com.scare.app.data.remote.AccessTokenProvider
import com.scare.app.data.remote.ExerciseRecordApi
import com.scare.app.data.remote.recordIo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

sealed interface RecordSaveResult {
    data class Saved(val record: StoredExerciseRecord) : RecordSaveResult
    /** Only this candidate has no earlier unresolved attempt in this repository. */
    data class ConfirmedRejected(val code: String) : RecordSaveResult
    data class OutcomeUnknown(val code: String? = null) : RecordSaveResult
    data object IdempotencyConflict : RecordSaveResult
    data object Unauthenticated : RecordSaveResult
    data object AuthContextChanged : RecordSaveResult
    data object LocalPayloadConflict : RecordSaveResult
    data object InvalidSummary : RecordSaveResult
}
sealed interface RecordReadResult<out T> {
    data class Success<T>(val value: T) : RecordReadResult<T>
    data class Rejected(val status: Int, val code: String?) : RecordReadResult<Nothing>
    data object Unauthenticated : RecordReadResult<Nothing>
    data object Unavailable : RecordReadResult<Nothing>
}
data class StoredRecordPage(val content: List<StoredExerciseRecord>, val page: Int,
    val size: Int, val totalElements: Long, val totalPages: Int)

/** One application/account-scoped instance. Never replace it to resolve uncertain saves. */
class ExerciseRecordRepository(private val api: ExerciseRecordApi, private val tokens: AccessTokenProvider,
    private val pendingStore: PendingRecordStore? = null) {
    private data class Candidate(val snapshot: RecordSaveSnapshot, val authFingerprint: String,
        var unresolved: Boolean = false, var saved: StoredExerciseRecord? = null)
    private val candidates = mutableMapOf<String, Candidate>()
    private val saveMutex = Mutex()

    suspend fun createRecord(snapshot: RecordSaveSnapshot): RecordSaveResult = saveMutex.withLock {
        val token = tokens.accessToken()?.takeIf { it.isNotBlank() }
            ?: return@withLock RecordSaveResult.Unauthenticated
        val fingerprint = tokens.accountScope(token)
        val previous = candidates[snapshot.candidateId]
        if (previous != null && previous.snapshot.request != snapshot.request)
            return@withLock RecordSaveResult.LocalPayloadConflict
        if (previous != null && previous.authFingerprint != fingerprint)
            return@withLock RecordSaveResult.AuthContextChanged
        val entry = previous ?: Candidate(snapshot, fingerprint).also { candidates[snapshot.candidateId] = it }
        entry.saved?.let { return@withLock RecordSaveResult.Saved(it) }
        val hadUnknown = entry.unresolved
        // Mark BEFORE dispatch: cancellation at the dispatcher boundary is also ambiguous.
        entry.unresolved = true
        try {
            recordIo {
                pendingStore?.put(fingerprint, entry.snapshot)
                val response = api.create(token, snapshot.candidateId, entry.snapshot.request)
                if (response.status == 201) {
                    val dto = api.record(response.body)
                    val record = ExerciseRecordMapper.record(dto)
                    val expected = entry.snapshot.request
                    require(record.exerciseType.name == expected.exerciseType &&
                        record.startedAt.toString() == expected.startedAt &&
                        record.endedAt.toString() == expected.endedAt &&
                        record.durationMs == expected.durationMs &&
                        record.repetitionCount == expected.repetitionCount &&
                        record.holdDurationMs == expected.holdDurationMs &&
                        record.score == expected.score && record.feedbackCodes == expected.feedbackCodes)
                    entry.saved = record
                    entry.unresolved = false
                    // A failed local cleanup cannot undo the acknowledged server save.
                    runCatching { pendingStore?.remove(fingerprint, snapshot.candidateId) }
                    RecordSaveResult.Saved(record)
                } else {
                    val code = api.error(response.body)?.code
                    when {
                        response.status == 409 && code == "EXERCISE_RECORD_IDEMPOTENCY_CONFLICT" ->
                            RecordSaveResult.IdempotencyConflict
                        !hadUnknown && isDefiniteRejection(response.status, code) -> {
                            entry.unresolved = false
                            RecordSaveResult.ConfirmedRejected(checkNotNull(code))
                        }
                        else -> RecordSaveResult.OutcomeUnknown(code)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            // Prompt cancellation may discard a completed rejection at the IO return boundary.
            entry.unresolved = true
            throw cancelled
        } catch (_: IOException) { RecordSaveResult.OutcomeUnknown()
        } catch (_: RuntimeException) { RecordSaveResult.OutcomeUnknown() }
    }

    suspend fun pendingRecord(): RecordSaveSnapshot? = saveMutex.withLock {
        val scope = tokens.accountScope() ?: return@withLock null
        recordIo { pendingStore?.first(scope) }
    }

    suspend fun listRecords(page: Int = 0, size: Int = 20): RecordReadResult<StoredRecordPage> {
        require(page >= 0 && size in 1..100)
        val token = tokens.accessToken()?.takeIf { it.isNotBlank() } ?: return RecordReadResult.Unauthenticated
        return read {
            val response = api.list(token, page, size)
            if (response.status != 200) RecordReadResult.Rejected(response.status, api.error(response.body)?.code)
            else {
                val dto = api.page(response.body)
                require(dto.page == page && dto.size == size && dto.totalElements >= 0 && dto.totalPages >= 0 &&
                    dto.content.size <= size)
                RecordReadResult.Success(StoredRecordPage(dto.content.map(ExerciseRecordMapper::record),
                    dto.page, dto.size, dto.totalElements, dto.totalPages))
            }
        }
    }
    suspend fun getRecord(recordId: Long): RecordReadResult<StoredExerciseRecord> {
        require(recordId > 0)
        val token = tokens.accessToken()?.takeIf { it.isNotBlank() } ?: return RecordReadResult.Unauthenticated
        return read {
            val response = api.detail(token, recordId)
            if (response.status != 200) RecordReadResult.Rejected(response.status, api.error(response.body)?.code)
            else RecordReadResult.Success(ExerciseRecordMapper.record(api.record(response.body)).also { require(it.recordId == recordId) })
        }
    }
    private suspend fun <T> read(block: () -> RecordReadResult<T>): RecordReadResult<T> =
        try { recordIo(block) } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: IOException) { RecordReadResult.Unavailable
        } catch (_: RuntimeException) { RecordReadResult.Unavailable }

    private fun isDefiniteRejection(status: Int, code: String?): Boolean = when (status) {
        400 -> code == "VALIDATION_ERROR"
        401 -> code in setOf("AUTH_REQUIRED", "AUTH_INVALID_TOKEN", "AUTH_TOKEN_EXPIRED", "AUTH_INVALID_CREDENTIALS")
        403 -> code in setOf("AUTH_FORBIDDEN", "USER_WITHDRAWN")
        else -> false
    }
}
