package com.scare.app.ui.records

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.google.gson.GsonBuilder
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.auth.AppIntegrationViewModel
import com.scare.app.presentation.navigation.*
import com.scare.app.presentation.records.*
import com.scare.app.ui.ScareApp
import com.scare.app.ui.theme.ScareTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.*
import java.util.concurrent.atomic.AtomicInteger

class RecordsReadIntegrationTest {
    @get:Rule val compose = createComposeRule()
    private val gson = GsonBuilder().serializeNulls().create()
    private val date = LocalDate.of(2026, 11, 7)
    private fun row(id: Long = 1, type: String = "SQUAT", start: String = "2026-11-07T00:00:00Z") =
        ExerciseRecordResponse(id, type, start, Instant.parse(start).plusSeconds(5).toString(), 5000,
            if (type == "PLANK") null else 1, if (type == "PLANK") 1500 else null, null, null, start)
    private fun page(rows: List<ExerciseRecordResponse>) =
        ApiResponse(200, gson.toJson(ExerciseRecordPageResponse(rows, 0, 100, rows.size.toLong(), if (rows.isEmpty()) 0 else 1)))
    private fun model(transport: ApiTransport, token: String? = "read-ui-test") = RecordsViewModel(
        ExerciseRecordRepository(ExerciseRecordApi(transport), AccessTokenProvider { token }),
        { ZoneId.of("Asia/Seoul") }, { date })
    private fun show(vm: RecordsViewModel) {
        compose.setContent { ScareTheme { RecordsRootScreen({}, {}, {}, records = vm) } }
        compose.waitUntil(5000) { vm.state.value.status != RecordsLoadStatus.LOADING }
    }
    @Test fun successfulEmptyIsDistinctFromNetworkErrorAndRetry() {
        var calls = 0
        val vm = model(ApiTransport { _, _, _, _, _ ->
            calls++
            if (calls == 1) ApiResponse(503, "") else page(emptyList())
        })
        show(vm)
        compose.onNodeWithTag("records_error").assertExists()
        compose.onNodeWithTag("records_empty").assertDoesNotExist()
        compose.onNodeWithTag("records_retry").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.status == RecordsLoadStatus.EMPTY }
        compose.onNodeWithTag("records_empty").assertExists()
    }
    @Test fun serverCardsDateFilteringAndDetailGetUseAcceptedValuesWithoutFakeStats() {
        val detailIds = mutableListOf<String>()
        val vm = model(ApiTransport { _, path, _, _, _ ->
            if (path.contains("?")) page(listOf(row(42), row(43, "PLANK"), row(44, start = "2026-11-06T00:00:00Z")))
            else {
                detailIds += path
                ApiResponse(200, gson.toJson(row(42)))
            }
        })
        show(vm)
        compose.onNodeWithTag("record_card_42").assertExists()
        compose.onNodeWithTag("record_card_44").assertDoesNotExist()
        compose.onNodeWithTag("record_card_42").assert(hasText("1회"))
        compose.onNodeWithTag("record_card_43").assert(hasText("1.5초"))
        compose.onNodeWithTag("records_open_weekly").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("record_card_42").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.detail?.status == RecordsLoadStatus.CONTENT }
        compose.onNodeWithTag("records_detail").assertExists()
        compose.onNodeWithText("00:05").assertExists()
        compose.onNodeWithTag("records_detail_no_sets").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("records_detail_no_feedback").performScrollTo().assertIsDisplayed()
        listOf("전체 점수", "AI 종합 분석", "수행 세트", "세트별 기록", "완료 세트", "정상", "비정상").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        compose.runOnIdle { assertEquals(listOf("/api/v1/exercise-records/42"), detailIds) }
        compose.onNodeWithTag("records_back").performScrollTo().performClick()
        compose.onNodeWithTag("records_date_2026-11-06").performScrollTo().performClick()
        compose.onNodeWithTag("record_card_44").assertExists()
        compose.onNodeWithTag("record_card_42").assertDoesNotExist()
    }
    @Test fun failedDetailRetryLoadsFreshDetailInsteadOfListModel() {
        val requests = AtomicInteger()
        val vm = model(ApiTransport { _, path, _, _, _ ->
            if (path.contains("?")) page(listOf(row()))
            else if (requests.incrementAndGet() == 1) ApiResponse(500, "")
            else ApiResponse(200, gson.toJson(row().copy(repetitionCount = 7)))
        })
        show(vm)
        compose.onNodeWithTag("record_card_1").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.detail?.status == RecordsLoadStatus.ERROR }
        compose.onNodeWithTag("record_detail_error").assertExists()
        compose.onNodeWithTag("record_detail_retry").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.value.detail?.status == RecordsLoadStatus.CONTENT }
        compose.onNodeWithText("7회").assertExists()
        assertEquals(date, vm.state.value.calendar.selectedDate)
    }
    @Test fun unauthorizedDoesNotRenderEmpty() {
        val vm = model(ApiTransport { _, _, _, _, _ -> ApiResponse(401, """{"code":"AUTH_TOKEN_EXPIRED"}""") })
        show(vm)
        compose.onNodeWithTag("records_unauthenticated").assertExists()
        compose.onNodeWithTag("records_empty").assertDoesNotExist()
    }
    @Test fun productionRepositoryInjectionRefreshesOnTabReentryWithoutWorkoutsOrCameras() {
        val requests = AtomicInteger()
        val owner = AppIntegrationViewModel("https://example.test", recordTransport =
            ApiTransport { method, _, token, _, _ ->
                assertEquals("GET", method); assertEquals("graph-read-test", token)
                requests.incrementAndGet(); page(listOf(row()))
            })
        owner.session.activate(TokenResponse("graph-read-test", "test-refresh", "Bearer"))
        val store = ViewModelStore()
        val vm = ViewModelProvider(store, owner.recordsFactory)[RecordsViewModel::class.java]
        val core = ExerciseNavigationViewModel()
        val app = AppNavigationViewModel()
        compose.runOnUiThread { app.openRecords(core) }
        compose.setContent { ScareTheme {
            ScareApp(app, core, factoryProvider = { error("Records must not allocate workout owner") },
                cameraContent = { _, _, _ -> error("Records must not allocate camera") }, recordsViewModel = vm)
        } }
        compose.waitUntil(5000) { requests.get() == 1 && vm.state.value.status == RecordsLoadStatus.CONTENT }
        compose.onNodeWithTag("records_bottom_bar").assertExists()
        compose.runOnIdle { assertNull(core.sessionEntry); assertEquals(1, requests.get()); app.openCoreRoot(core, ExerciseDestination.HOME) }
        compose.waitForIdle()
        compose.runOnIdle { app.openRecords(core) }
        compose.waitUntil(5000) { requests.get() == 2 && vm.state.value.status == RecordsLoadStatus.CONTENT }
        compose.runOnIdle { assertNull(core.sessionEntry); store.clear() }
    }
}
