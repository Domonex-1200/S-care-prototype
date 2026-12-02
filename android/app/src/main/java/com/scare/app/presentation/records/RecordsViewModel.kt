package com.scare.app.presentation.records

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.mapper.StoredExerciseRecord
import com.scare.app.data.repository.*
import com.scare.app.ui.records.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

enum class RecordsLoadStatus { LOADING, EMPTY, CONTENT, ERROR, UNAUTHENTICATED }
data class RecordsDetailState(val recordId: Long, val status: RecordsLoadStatus,
    val record: WorkoutRecordUiModel? = null)
data class RecentWorkoutUiState(val status: RecordsLoadStatus = RecordsLoadStatus.LOADING,
    val record: WorkoutRecordUiModel? = null)
data class RecordsReadUiState(val status: RecordsLoadStatus = RecordsLoadStatus.LOADING,
    val calendar: RecordsCalendarUiState, val detail: RecordsDetailState? = null)

/** Retained read owner; never creates a client, token store, workout or camera resource. */
class RecordsViewModel(
    private val repository: ExerciseRecordRepository?,
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val today: () -> LocalDate = { LocalDate.now(zoneProvider()) },
    private val requestScope: CoroutineScope? = null
) : ViewModel() {
    private var zone = zoneProvider()
    private var date = today()
    private var month = YearMonth.from(date)
    private var records = emptyList<WorkoutRecordUiModel>()
    val availableRecords: List<WorkoutRecordUiModel> get() = records.toList()
    private val mutable = MutableStateFlow(RecordsReadUiState(calendar = calendar()))
    val state = mutable.asStateFlow()
    private var entered = false
    private var listJob: Job? = null
    private var detailJob: Job? = null
    private var listGeneration = 0L
    private var detailGeneration = 0L

    suspend fun latestWorkout(): RecentWorkoutUiState {
        val repo = repository ?: return RecentWorkoutUiState(RecordsLoadStatus.ERROR)
        val result = repo.listRecords(0, 1)
        if (result !is RecordReadResult.Success) return RecentWorkoutUiState(result.status())
        val record = result.value.content.firstOrNull()?.toRecordsUi(zoneProvider())
        return RecentWorkoutUiState(if (record == null) RecordsLoadStatus.EMPTY else RecordsLoadStatus.CONTENT, record)
    }

    fun enter() {
        if (entered) return
        entered = true
        zone = zoneProvider()
        refresh()
    }
    fun leave() {
        entered = false
        listGeneration++; detailGeneration++
        listJob?.cancel(); detailJob?.cancel()
        mutable.value = state.value.copy(detail = null)
    }
    /** Account boundary: invalidate requests before removing every cached list/detail metric. */
    fun clearForAuthChange() {
        leave()
        listJob = null; detailJob = null
        records = emptyList()
        zone = zoneProvider(); date = today(); month = YearMonth.from(date)
        mutable.value = RecordsReadUiState(calendar = calendar())
    }
    fun refresh() {
        if (!entered || listJob?.isActive == true) return
        val repo = repository
        if (repo == null) {
            mutable.value = state.value.copy(status = RecordsLoadStatus.ERROR)
            return
        }
        val generation = ++listGeneration
        mutable.value = state.value.copy(status = RecordsLoadStatus.LOADING, detail = null)
        detailGeneration++; detailJob?.cancel()
        listJob = (requestScope ?: viewModelScope).launch {
            val collected = linkedMapOf<Long, StoredExerciseRecord>()
            var page = 0
            var totalPages: Int? = null
            var totalElements: Long? = null
            do {
                when (val result = repo.listRecords(page, 100)) {
                    is RecordReadResult.Success -> {
                        if (!entered || generation != listGeneration) return@launch
                        val value = result.value
                        val pages = (value.totalElements / 100 + if (value.totalElements % 100 > 0) 1 else 0)
                        if (value.totalPages.toLong() != pages ||
                            totalPages != null && (totalPages != value.totalPages || totalElements != value.totalElements)) {
                            failList(RecordsLoadStatus.ERROR); return@launch
                        }
                        totalPages = value.totalPages
                        totalElements = value.totalElements
                        for (record in value.content) {
                            val previous = collected.put(record.recordId, record)
                            if (previous != null && previous != record) {
                                failList(RecordsLoadStatus.ERROR); return@launch
                            }
                        }
                    }
                    else -> {
                        if (entered && generation == listGeneration) failList(result.status())
                        return@launch
                    }
                }
                page++
            } while (page < requireNotNull(totalPages))
            if (!entered || generation != listGeneration) return@launch
            // Offset pagination can shift while records are added. Never publish incomplete monthly totals.
            if (collected.size.toLong() != totalElements) {
                failList(RecordsLoadStatus.ERROR); return@launch
            }
            records = collected.values.sortedWith(compareByDescending<StoredExerciseRecord> { it.startedAt }
                .thenByDescending { it.recordId }).map { it.toRecordsUi(zone) }
            mutable.value = RecordsReadUiState(
                if (records.isEmpty()) RecordsLoadStatus.EMPTY else RecordsLoadStatus.CONTENT, calendar())
        }
    }
    fun selectDate(value: LocalDate) {
        if (YearMonth.from(value) != month) return
        date = value
        mutable.value = state.value.copy(calendar = calendar())
    }
    fun selectPeriodDate(value: LocalDate) {
        month = YearMonth.from(value)
        selectDate(value)
    }
    fun changeMonth(delta: Long) {
        month = month.plusMonths(delta)
        date = month.atDay(minOf(date.dayOfMonth, month.lengthOfMonth()))
        mutable.value = state.value.copy(calendar = calendar())
    }
    fun openDetail(id: Long) {
        if (state.value.status != RecordsLoadStatus.CONTENT || records.none { it.id == id.toString() }) return
        loadDetail(id)
    }
    fun retryDetail() { state.value.detail?.let { loadDetail(it.recordId) } }
    fun closeDetail() {
        detailGeneration++; detailJob?.cancel()
        mutable.value = state.value.copy(detail = null)
    }
    private fun loadDetail(id: Long) {
        if (state.value.detail?.let { it.recordId == id && it.status == RecordsLoadStatus.LOADING } == true) return
        detailJob?.cancel()
        val generation = ++detailGeneration
        mutable.value = state.value.copy(detail = RecordsDetailState(id, RecordsLoadStatus.LOADING))
        val repo = repository
        if (repo == null) {
            mutable.value = state.value.copy(detail = RecordsDetailState(id, RecordsLoadStatus.ERROR))
            return
        }
        detailJob = (requestScope ?: viewModelScope).launch {
            val result = repo.getRecord(id)
            if (!entered || generation != detailGeneration) return@launch
            val detail = when (result) {
                is RecordReadResult.Success -> RecordsDetailState(id, RecordsLoadStatus.CONTENT, result.value.toRecordsUi(zone))
                else -> RecordsDetailState(id, result.status())
            }
            mutable.value = state.value.copy(detail = detail)
        }
    }
    private fun failList(status: RecordsLoadStatus) {
        mutable.value = state.value.copy(status = status)
    }
    private fun RecordReadResult<*>.status(): RecordsLoadStatus = when (this) {
        RecordReadResult.Unauthenticated -> RecordsLoadStatus.UNAUTHENTICATED
        is RecordReadResult.Rejected -> if (status == 401) RecordsLoadStatus.UNAUTHENTICATED else RecordsLoadStatus.ERROR
        else -> RecordsLoadStatus.ERROR
    }
    private fun calendar(): RecordsCalendarUiState {
        val monthly = records.filter { YearMonth.from(it.date) == month }
        return RecordsCalendarUiState(month, date, monthly.map { it.date }.toSet(),
            RecordsMonthlySummary(monthly.size,
                monthly.takeIf { it.all { record -> record.completedSets != null } }?.sumOf { requireNotNull(it.completedSets) },
                monthly.map { it.exerciseType }.distinct().size),
            monthly.filter { it.date == date })
    }
    override fun onCleared() {
        leave()
        super.onCleared()
    }
}
