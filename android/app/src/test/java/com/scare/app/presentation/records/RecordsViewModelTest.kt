package com.scare.app.presentation.records

import com.google.gson.GsonBuilder
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.ui.records.RecordPerformance
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RecordsViewModelTest {
    private val gson = GsonBuilder().serializeNulls().create()
    private val date = LocalDate.of(2026, 11, 7)
    private fun row(id: Long = 1, type: String = "SQUAT", start: String = "2026-11-07T00:00:00Z") =
        ExerciseRecordResponse(id, type, start, Instant.parse(start).plusSeconds(5).toString(), 5000,
            if (type == "PLANK") null else 1, if (type == "PLANK") 1500 else null, null, null, start)
    private fun page(rows: List<ExerciseRecordResponse>, index: Int = 0, total: Long = rows.size.toLong()) =
        ApiResponse(200, gson.toJson(ExerciseRecordPageResponse(rows, index, 100, total,
            (total / 100 + if (total % 100 > 0) 1 else 0).toInt())))
    private fun repository(transport: ApiTransport, token: String? = "read-test-T") =
        ExerciseRecordRepository(ExerciseRecordApi(transport), AccessTokenProvider { token })
    private fun CoroutineScope.vm(transport: ApiTransport, zone: ZoneId = ZoneId.of("Asia/Seoul"), token: String? = "read-test-T") =
        RecordsViewModel(repository(transport, token), { zone }, { date }, this)
    private suspend fun settle(vm: RecordsViewModel) {
        withTimeout(5000) {
            while (vm.state.value.status == RecordsLoadStatus.LOADING ||
                vm.state.value.detail?.status == RecordsLoadStatus.LOADING) delay(1)
        }
    }
    @Test fun successfulZeroRecordsIsEmpty() = runBlocking {
        val vm = vm(ApiTransport { _, _, _, _, _ -> page(emptyList()) })
        vm.enter(); settle(vm)
        assertEquals(RecordsLoadStatus.EMPTY, vm.state.value.status)
        assertTrue(vm.state.value.calendar.workoutDates.isEmpty())
    }
    @Test fun acceptedRepetitionHasNoInventedMetrics() = runBlocking {
        val vm = vm(ApiTransport { method, _, token, _, _ ->
            assertEquals("GET", method); assertEquals("read-test-T", token); page(listOf(row()))
        })
        vm.enter(); settle(vm)
        val record = vm.state.value.calendar.selectedRecords.single()
        assertEquals(RecordPerformance.Repetitions(1), record.performance)
        assertNull(record.completedSets); assertNull(record.statusLabel)
        assertTrue(record.sets.isEmpty()); assertNull(record.movements); assertNull(record.commonError)
        assertNull(vm.state.value.calendar.summary.completedSets)
        assertEquals(5000L, record.durationMs)
    }
    @Test fun plankPreservesExactHoldMillisecondsIndependentlyOfDuration() = runBlocking {
        val vm = vm(ApiTransport { _, _, _, _, _ -> page(listOf(row(type = "PLANK"))) })
        vm.enter(); settle(vm)
        val record = vm.state.value.calendar.selectedRecords.single()
        assertEquals(RecordPerformance.HoldMilliseconds(1500), record.performance)
        assertEquals(5000L, record.durationMs)
    }
    @Test fun deviceZoneDeterminesBothDateAndTimeIncludingMonthBoundary() = runBlocking {
        val vm = vm(ApiTransport { _, _, _, _, _ -> page(listOf(row(start = "2026-10-31T16:30:00Z"))) })
        vm.enter(); settle(vm)
        vm.selectDate(LocalDate.of(2026, 11, 1))
        val record = vm.state.value.calendar.selectedRecords.single()
        assertEquals(LocalDate.of(2026, 11, 1), record.date)
        assertEquals("01:30", record.timeLabel)
        assertEquals(setOf(record.date), vm.state.value.calendar.workoutDates)
    }
    @Test fun dateSelectionFiltersWithoutAnotherRequest() = runBlocking {
        var calls = 0
        val vm = vm(ApiTransport { _, _, _, _, _ ->
            calls++; page(listOf(row(), row(2, start = "2026-11-06T00:00:00Z")))
        })
        vm.enter(); settle(vm)
        vm.selectDate(date.minusDays(1))
        assertEquals(listOf("2"), vm.state.value.calendar.selectedRecords.map { it.id })
        assertEquals(1, calls)
    }
    @Test fun allPagesMustFinishBeforeContentAndMonthlyTotals() = runBlocking {
        val paths = mutableListOf<String>()
        val vm = vm(ApiTransport { _, path, _, _, _ ->
            paths += path
            if (path.contains("page=0")) page((1L..100L).map { row(it) }, total = 102)
            else page(listOf(row(101), row(102)), 1, 102)
        })
        vm.enter(); settle(vm)
        assertEquals(RecordsLoadStatus.CONTENT, vm.state.value.status)
        assertEquals(102, vm.state.value.calendar.summary.workouts)
        assertEquals(102, vm.state.value.calendar.selectedRecords.map { it.id }.distinct().size)
        assertEquals(listOf("/api/v1/exercise-records?page=0&size=100", "/api/v1/exercise-records?page=1&size=100"), paths)
    }
    @Test fun duplicateOffsetPageCannotProduceDoubleCountOrFalseCompleteTotals() = runBlocking {
        val vm = vm(ApiTransport { _, path, _, _, _ ->
            if (path.contains("page=0")) page((1L..100L).map { row(it) }, total = 101)
            else page(listOf(row(100)), 1, 101)
        })
        vm.enter(); settle(vm)
        assertEquals(RecordsLoadStatus.ERROR, vm.state.value.status)
        assertTrue(vm.state.value.calendar.selectedRecords.isEmpty())
    }
    @Test fun secondPageFailureIsErrorRatherThanPartialContent() = runBlocking {
        val vm = vm(ApiTransport { _, path, _, _, _ ->
            if (path.contains("page=0")) page((1L..100L).map { row(it) }, total = 101)
            else throw IOException("offline")
        })
        vm.enter(); settle(vm)
        assertEquals(RecordsLoadStatus.ERROR, vm.state.value.status)
    }
    @Test fun networkAndServerErrorsAreNotEmpty() = runBlocking {
        for (transport in listOf(ApiTransport { _, _, _, _, _ -> throw IOException("offline") },
            ApiTransport { _, _, _, _, _ -> ApiResponse(500, "") })) {
            val vm = vm(transport); vm.enter(); settle(vm)
            assertEquals(RecordsLoadStatus.ERROR, vm.state.value.status)
        }
    }
    @Test fun unauthenticatedDoesNotDispatchAnd401IsUnauthenticated() = runBlocking {
        val noToken = vm(ApiTransport { _, _, _, _, _ -> error("must not send") }, token = null)
        noToken.enter(); settle(noToken)
        assertEquals(RecordsLoadStatus.UNAUTHENTICATED, noToken.state.value.status)
        val rejected = vm(ApiTransport { _, _, _, _, _ -> ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") })
        rejected.enter(); settle(rejected)
        assertEquals(RecordsLoadStatus.UNAUTHENTICATED, rejected.state.value.status)
    }
    @Test fun detailUsesRealIdRetryAndRetainsMonthAndDate() = runBlocking {
        var details = 0
        val vm = vm(ApiTransport { _, path, _, _, _ ->
            if (path.contains("?")) page(listOf(row(42, start = "2026-10-07T00:00:00Z")))
            else {
                assertEquals("/api/v1/exercise-records/42", path); details++
                if (details == 1) ApiResponse(503, "") else ApiResponse(200, gson.toJson(row(42, start = "2026-10-07T00:00:00Z")))
            }
        })
        vm.enter(); settle(vm)
        vm.changeMonth(-1)
        vm.selectDate(LocalDate.of(2026, 10, 7))
        vm.openDetail(42); settle(vm)
        assertEquals(RecordsLoadStatus.ERROR, vm.state.value.detail?.status)
        vm.retryDetail(); settle(vm)
        assertEquals("42", vm.state.value.detail?.record?.id)
        vm.closeDetail()
        assertEquals(LocalDate.of(2026, 10, 7), vm.state.value.calendar.selectedDate)
        assertEquals(YearMonth.of(2026, 10), vm.state.value.calendar.month)
        assertEquals(2, details)
    }
    @Test fun enteringOnceIsIdempotentAndReentryRefreshesNewRecords() = runBlocking {
        var calls = 0
        val vm = vm(ApiTransport { _, _, _, _, _ -> calls++; page(if (calls == 1) emptyList() else listOf(row())) })
        vm.enter(); vm.enter(); settle(vm); vm.enter()
        assertEquals(1, calls)
        vm.leave(); vm.enter(); settle(vm)
        assertEquals(2, calls)
        assertEquals(RecordsLoadStatus.CONTENT, vm.state.value.status)
    }
    @Test fun closeDetailRejectsLateResponse() = runBlocking {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val vm = vm(ApiTransport { _, path, _, _, _ ->
            if (path.contains("?")) page(listOf(row()))
            else {
                entered.countDown(); check(release.await(5, TimeUnit.SECONDS))
                ApiResponse(200, gson.toJson(row()))
            }
        })
        vm.enter(); settle(vm); vm.openDetail(1); yield()
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        vm.closeDetail(); release.countDown()
        coroutineContext[Job]!!.children.toList().joinAll()
        assertNull(vm.state.value.detail)
        assertEquals(RecordsLoadStatus.CONTENT, vm.state.value.status)
    }
    @Test fun unconfiguredRepositoryIsErrorNotEmpty() = runBlocking {
        val vm = RecordsViewModel(null, today = { date }, requestScope = this)
        vm.enter()
        assertEquals(RecordsLoadStatus.ERROR, vm.state.value.status)
    }
}
