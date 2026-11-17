package com.scare.app.presentation.records

import com.scare.app.data.mapper.RecordSaveSnapshot
import com.scare.app.data.repository.ExerciseRecordRepository
import com.scare.app.data.repository.RecordSaveResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Separate from local workout completion. Retain this owner across Result recreation. */
class CompletedRecordPersistence(private val repository: ExerciseRecordRepository) {
    private val mutex = Mutex()
    var latest: RecordSaveResult? = null
        private set
    suspend fun save(snapshot: RecordSaveSnapshot): RecordSaveResult = mutex.withLock {
        repository.createRecord(snapshot).also { latest = it }
    }
}
