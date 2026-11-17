package com.scare.app.presentation.exercise.session

import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.repository.ExerciseRecordRepository
import com.scare.app.data.repository.RecordSaveResult
import com.scare.app.session.WorkoutSaveAttempt
import com.scare.app.session.WorkoutSaveCandidate
import com.scare.app.session.WorkoutSaveStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Lifecycle-scoped caller only, never a camera callback.
 * Unsupported results remain explicit. Live save stays disabled pending conflict/resolution UX.
 */
class WorkoutRecordSaveAdapter(private val repository: ExerciseRecordRepository) {
    private val mutex = Mutex()
    private val results = mutableMapOf<Pair<String, String>, RecordSaveResult>()

    /** Repeated delivery of the same attempt never sends a second request. */
    suspend fun save(candidate: WorkoutSaveCandidate, attempt: WorkoutSaveAttempt,
        accept: (candidateId: String, requestId: String, status: WorkoutSaveStatus) -> Unit): RecordSaveResult =
        mutex.withLock {
            require(candidate.candidateId == attempt.candidateId && attempt.status == WorkoutSaveStatus.IN_FLIGHT)
            val key = attempt.candidateId to attempt.requestId
            results[key] ?: performAndRecord(candidate, attempt, accept)
        }

    /** Explicit reconciliation only: original candidate, payload and request identity are retained. */
    suspend fun resolveUnknown(candidate: WorkoutSaveCandidate, attempt: WorkoutSaveAttempt,
        accept: (candidateId: String, requestId: String, status: WorkoutSaveStatus) -> Unit): RecordSaveResult =
        mutex.withLock {
            require(candidate.candidateId == attempt.candidateId && attempt.status == WorkoutSaveStatus.OUTCOME_UNKNOWN)
            val key = attempt.candidateId to attempt.requestId
            val previous = results[key]
            require(previous != null) { "Resolution requires the original adapter and attempt history" }
            if (previous !is RecordSaveResult.OutcomeUnknown) previous
            else performAndRecord(candidate, attempt, accept)
        }

    /** Runs while holding the adapter mutex; cancellation bookkeeping never suspends. */
    private suspend fun performAndRecord(candidate: WorkoutSaveCandidate, attempt: WorkoutSaveAttempt,
        accept: (String, String, WorkoutSaveStatus) -> Unit): RecordSaveResult {
        val result = try {
            perform(candidate)
        } catch (cancelled: CancellationException) {
            try {
                recordAndPublish(RecordSaveResult.OutcomeUnknown(), candidate, attempt, accept)
            } catch (notificationFailure: Exception) {
                // A broken callback must not replace the original cancellation.
                if (notificationFailure !== cancelled) cancelled.addSuppressed(notificationFailure)
            }
            throw cancelled
        }
        recordAndPublish(result, candidate, attempt, accept)
        return result
    }

    private suspend fun perform(candidate: WorkoutSaveCandidate): RecordSaveResult {
        val snapshot = try { RecordSaveSnapshot.from(candidate) } catch (_: IllegalArgumentException) {
            return RecordSaveResult.InvalidSummary
        }
        return repository.createRecord(snapshot)
    }
    private fun recordAndPublish(result: RecordSaveResult, candidate: WorkoutSaveCandidate,
        attempt: WorkoutSaveAttempt, accept: (String, String, WorkoutSaveStatus) -> Unit) {
        val previous = results.put(attempt.candidateId to attempt.requestId, result)
        val status = controllerStatus(result)
        if (status != null && status != controllerStatus(previous)) {
            // Existing trusted callbacks guard owner disposal; no owner is created or retained here.
            accept(candidate.candidateId, attempt.requestId, status)
        }
    }

    private fun controllerStatus(result: RecordSaveResult?): WorkoutSaveStatus? = when (result) {
        is RecordSaveResult.Saved -> WorkoutSaveStatus.SAVED
        is RecordSaveResult.ConfirmedRejected -> WorkoutSaveStatus.NOT_SAVED_CONFIRMED
        is RecordSaveResult.OutcomeUnknown -> WorkoutSaveStatus.OUTCOME_UNKNOWN
        else -> null // Never disguise conflicts/missing auth as a controller decision.
    }
}
