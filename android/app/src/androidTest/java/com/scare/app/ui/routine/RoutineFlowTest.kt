package com.scare.app.ui.routine

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.RoutineApi
import com.scare.app.data.remote.TokenResponse
import com.scare.app.data.repository.RoutineDelete
import com.scare.app.data.repository.RoutineRead
import com.scare.app.data.repository.RoutineReadProblem
import com.scare.app.data.repository.RoutineRepository
import com.scare.app.data.repository.RoutineSave
import com.scare.app.data.repository.RoutineSaveProblem
import com.scare.app.presentation.routine.RoutineListing
import com.scare.app.presentation.routine.RoutineDraft
import com.scare.app.presentation.navigation.ExerciseDestination
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.presentation.routine.RoutineCatalog
import com.scare.app.routine.*
import com.scare.app.session.*
import com.scare.app.ui.exercise.ExerciseApp
import com.scare.app.ui.theme.ScareTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RoutineFlowTest {
    @get:Rule val compose = createComposeRule()
    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val goal = RoutineGoal.Repetition(RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 1))
    private fun uuid(n: Int) = "00000000-0000-0000-0000-${n.toString().padStart(12, '0')}"
    private val items = listOf(RoutineItem(uuid(1), 1, goal, 1000), RoutineItem(uuid(2), 2, goal, 12000),
        RoutineItem(uuid(3), 3, RoutineGoal.Hold(PlankWorkoutGoal(1000, 1)), 0))
    private val template = RoutineTemplate.create(1, 0, "기본 구성 예시", items)
    private val personal = RoutineDefinition.create(1, 5, "개인 구성 예시", items, RoutineTemplateOrigin(1, 0))
    private val content = RoutineCatalog.Content(listOf(template), listOf(personal))
    private fun reveal(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("routine_body").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }
    private fun show(catalog: RoutineCatalog = RoutineCatalog.Unavailable) {
        compose.setContent { ScareTheme { RoutineFlow({}, catalog = catalog) } }
    }

    @Test fun productionHomeOpensAnHonestUnavailablePageAndBackDoesNotAllocateAWorkout() {
        val nav = ExerciseNavigationViewModel()
        compose.setContent { ScareTheme { ExerciseApp(nav, factoryProvider = { error("Unexpected exercise owner") },
            cameraContent = { _, _, _ -> error("Unexpected camera") }) } }
        compose.onNodeWithTag("home_open_routines").performScrollTo().performClick()
        reveal("routine_unavailable").assertIsDisplayed()
        compose.onNodeWithText(template.name).assertDoesNotExist()
        Espresso.pressBack()
        compose.onNodeWithTag("home_open_routines").assertExists()
        compose.runOnIdle { assertEquals(ExerciseDestination.HOME, nav.destination); assertNull(nav.sessionEntry) }
    }

    @Test fun listDistinguishesLoadingEmptyErrorAndUnavailable() {
        var catalog by mutableStateOf<RoutineCatalog>(RoutineCatalog.Loading)
        compose.setContent { ScareTheme { RoutineFlow({}, catalog = catalog) } }
        reveal("routine_loading").assertIsDisplayed()
        compose.runOnIdle { catalog = RoutineCatalog.Empty }
        reveal("routine_empty").assertIsDisplayed()
        compose.runOnIdle { catalog = RoutineCatalog.Error }
        reveal("routine_error").assertIsDisplayed()
        compose.runOnIdle { catalog = RoutineCatalog.Unavailable }
        reveal("routine_unavailable").assertIsDisplayed()
    }

    @Test fun partialFailureKeepsPersonalDetailsAvailableAndRetriesOnlyTemplates() {
        var catalog by mutableStateOf<RoutineCatalog>(
            RoutineCatalog.Groups(RoutineRead.Failure(RoutineReadProblem.SERVER), RoutineRead.Success(listOf(personal)))
        )
        var templateRetries = 0
        var personalRetries = 0
        compose.setContent {
            ScareTheme {
                RoutineFlow({}, catalog = catalog,
                    onRetryTemplates = {
                        templateRetries++
                        catalog = RoutineCatalog.Groups(null, RoutineRead.Success(listOf(personal)))
                    },
                    onRetryPersonal = { personalRetries++ },
                    loadDetail = { entry ->
                        assertEquals(RoutineListing.Personal(personal), entry)
                        RoutineRead.Success(entry)
                    })
            }
        }
        reveal("routine_template_error").assertIsDisplayed()
        reveal("routine_personal_1").performClick()
        reveal("routine_detail_item_1").assertIsDisplayed()
        Espresso.pressBack()
        reveal("routine_template_retry").performClick()
        reveal("routine_template_loading").assertIsDisplayed()
        reveal("routine_personal_1").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, templateRetries)
            assertEquals(0, personalRetries)
        }
    }

    @Test fun separateCatalogGroupsAndDuplicateItemDetailsKeepCopyAnUnsavedDraft() {
        show(content)
        compose.onNodeWithTag("routine_body").performScrollToNode(hasText(resources.getString(R.string.routine_templates)))
        reveal("routine_personal_1").assertExists()
        compose.onNodeWithTag("routine_body").performScrollToNode(hasText(resources.getString(R.string.routine_personal)))
        reveal("routine_template_1").performClick()
        reveal("routine_detail_item_1").assertIsDisplayed()
        reveal("routine_detail_item_2").assertIsDisplayed()
        reveal("routine_detail_item_3").assertIsDisplayed()
        compose.onNodeWithTag("routine_body").performScrollToNode(hasText("세트당 1초 유지 · 1세트"))
        reveal("routine_run_all").assertIsNotEnabled()
        reveal("routine_copy").performClick()
        reveal("routine_name").assertTextContains(template.name)
        reveal("routine_review_save").assertIsEnabled().performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        reveal("routine_name").assertTextContains(template.name)
        compose.onNodeWithTag("exercise_page_back").performClick()
        reveal("routine_copy").assertExists()
        compose.onNodeWithTag("exercise_page_back").performClick()
        reveal("routine_personal_1").assertExists()
    }

    @Test fun draftRequiresValidInputsAndCancellingConfirmationPreservesEditedValues() {
        show()
        reveal("routine_create").performClick()
        reveal("routine_review_save").assertIsNotEnabled()
        reveal("routine_name").performTextReplacement("내 루틴")
        reveal("routine_add_SQUAT").performClick()
        reveal("routine_add_SQUAT").performClick()
        reveal("routine_draft_1").assertExists()
        reveal("routine_draft_2_up").performClick()
        reveal("routine_draft_1_remove").performClick()
        reveal("routine_draft_2_target").performTextReplacement("0")
        reveal("routine_draft_2_sets").performTextReplacement("2")
        reveal("routine_draft_2_rest").performTextReplacement("0")
        reveal("routine_review_save").assertIsNotEnabled()
        reveal("routine_draft_2_target").performTextReplacement("5")
        reveal("routine_review_save").assertIsEnabled().performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        compose.onNodeWithTag("exercise_page_back").performClick()
        compose.onNodeWithTag("routine_keep_editing").performClick()
        reveal("routine_draft_2_target").assertTextContains("5")
        compose.onNodeWithTag("exercise_page_back").performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        reveal("routine_unavailable").assertExists()
    }

    @Test fun editCancelAndUnavailableDeleteDoNotChangePersonalDefinition() {
        show(content)
        reveal("routine_personal_1").performClick()
        reveal("routine_delete").performClick()
        compose.onNodeWithText(resources.getString(R.string.routine_delete_unavailable, personal.name)).assertIsDisplayed()
        compose.onNodeWithText(resources.getString(R.string.routine_close)).performClick()
        reveal("routine_edit").performClick()
        reveal("routine_name").performTextReplacement("변경")
        compose.onNodeWithTag("exercise_page_back").performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        compose.onNodeWithTag("routine_body").performScrollToNode(hasText(personal.name))
        compose.onNodeWithText("변경").assertDoesNotExist()
    }

    @Test fun createAndEditReturnToTheListWithConfirmedServerData() {
        var catalog by mutableStateOf<RoutineCatalog>(RoutineCatalog.Empty)
        val submitted = mutableListOf<RoutineDraft>()
        compose.setContent {
            ScareTheme {
                RoutineFlow({}, catalog = catalog, saveRoutine = { draft ->
                    submitted.add(draft)
                    val saved = RoutineDefinition.create(1, submitted.size.toLong() - 1, draft.name, items)
                    catalog = RoutineCatalog.Content(emptyList(), listOf(saved))
                    RoutineSave.Success(saved)
                })
            }
        }
        reveal("routine_create").performClick()
        reveal("routine_name").performTextReplacement("새 루틴")
        reveal("routine_add_SQUAT").performClick()
        reveal("routine_draft_1_target").performTextReplacement("3")
        reveal("routine_draft_1_sets").performTextReplacement("1")
        reveal("routine_draft_1_rest").performTextReplacement("0")
        reveal("routine_review_save").performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        reveal("routine_save_success").assertIsDisplayed()
        reveal("routine_personal_1").assertTextContains("새 루틴").performClick()
        reveal("routine_edit").performClick()
        reveal("routine_review_save").assertIsNotEnabled()
        reveal("routine_name").performTextReplacement("수정 루틴")
        reveal("routine_review_save").performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        reveal("routine_personal_1").assertTextContains("수정 루틴")
        compose.runOnIdle {
            assertEquals(listOf("새 루틴", "수정 루틴"), submitted.map { it.name })
            assertNull(submitted[0].source)
            assertEquals(0L, (submitted[1].source as RoutineListing.Personal).value.revision)
        }
    }

    @Test fun savingDisablesControlsAndAnUnknownOutcomePreservesDraftWithoutRetrying() {
        val response = CompletableDeferred<RoutineSave>()
        var requests = 0
        compose.setContent {
            ScareTheme {
                RoutineFlow({}, catalog = content, saveRoutine = {
                    requests++
                    response.await()
                })
            }
        }
        reveal("routine_personal_1").performClick()
        reveal("routine_edit").performClick()
        reveal("routine_name").performTextReplacement("입력한 이름")
        reveal("routine_review_save").performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        reveal("routine_save_progress").assertIsDisplayed()
        reveal("routine_review_save").assertIsNotEnabled()
        compose.onNodeWithTag("exercise_page_back").performClick()
        reveal("routine_name").assertIsNotEnabled()
        response.complete(RoutineSave.Failure(RoutineSaveProblem.OUTCOME_UNKNOWN))
        reveal("routine_save_error").assertTextEquals(resources.getString(R.string.routine_save_unknown))
        reveal("routine_name").assertTextContains("입력한 이름")
        reveal("routine_review_save").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun connectedCopyAndDeleteRefreshOnlyThePersonalListAndKeepTheTemplate() {
        val requests = ConcurrentLinkedQueue<String>()
        val copied = AtomicBoolean(false)
        val token = InMemoryAuthSession().apply { activate(TokenResponse("access", "refresh", "Bearer")) }
        val repo = RoutineRepository(RoutineApi("https://example.test") { url ->
            object : HttpURLConnection(url) {
                private var body = ""
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = ByteArrayOutputStream()
                override fun getInputStream() = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
                override fun getResponseCode(): Int {
                    val key = "$requestMethod ${url.file}"
                    val response = when (key) {
                        "GET /api/v1/routine-templates?page=0&size=20" -> 200 to serverPage(serverTemplate)
                        "GET /api/v1/routine-templates/1" -> 200 to serverTemplate
                        "GET /api/v1/routines?page=0&size=20" -> 200 to serverPage(serverPersonal.takeIf { copied.get() })
                        "GET /api/v1/routines/1" -> if (copied.get()) 200 to serverPersonal else 404 to ""
                        "POST /api/v1/routine-templates/1/copies" -> {
                            check(copied.compareAndSet(false, true))
                            201 to serverPersonal
                        }
                        "DELETE /api/v1/routines/1?expectedRevision=5" -> {
                            check(copied.compareAndSet(true, false))
                            204 to ""
                        }
                        else -> error("Unexpected request $key")
                    }
                    body = response.second
                    requests.add(key)
                    return response.first
                }
            }
        }, token)
        compose.setContent { ScareTheme { ConnectedRoutineFlow(repo, {}, Modifier) } }
        awaitRoutineNode("routine_template_1").performClick()
        awaitRoutineNode("routine_copy").performClick()
        reveal("routine_name").performTextReplacement("개인 복사본")
        reveal("routine_copy_item_1").assertIsDisplayed()
        compose.onNodeWithTag("routine_draft_1_target").assertDoesNotExist()
        reveal("routine_review_save").performClick()
        compose.onNodeWithTag("routine_dialog_confirm").performClick()
        awaitRoutineNode("routine_save_success").assertTextEquals(resources.getString(R.string.routine_copy_success))
        awaitRoutineNode("routine_personal_1").assertTextContains("개인 복사본").performClick()

        awaitRoutineNode("routine_delete").performClick()
        compose.onNodeWithTag("routine_delete_cancel").performClick()
        assertTrue(requests.none { it.startsWith("DELETE ") })
        reveal("routine_delete").performClick()
        compose.onNodeWithTag("routine_delete_confirm").performClick()
        awaitRoutineNode("routine_delete_success").assertIsDisplayed()
        awaitRoutineNode("routine_personal_empty").assertIsDisplayed()
        reveal("routine_template_1").assertIsDisplayed()
        assertEquals(3, requests.count { it.startsWith("GET /api/v1/routines?") })
        assertEquals(1, requests.count { it.startsWith("POST ") })
        assertEquals(1, requests.count { it.startsWith("DELETE ") })
        assertEquals(1, requests.count { it.startsWith("GET /api/v1/routine-templates?") })
    }

    @Test fun deletionInProgressBlocksNavigationAndActiveExecutionKeepsTheDetail() {
        val response = CompletableDeferred<RoutineDelete>()
        var requests = 0
        compose.setContent {
            ScareTheme {
                RoutineFlow({}, catalog = content, deleteRoutine = {
                    requests++
                    response.await()
                })
            }
        }
        reveal("routine_personal_1").performClick()
        reveal("routine_delete").performClick()
        compose.onNodeWithTag("routine_delete_confirm").performClick()
        reveal("routine_delete_progress").assertIsDisplayed()
        reveal("routine_delete").assertIsNotEnabled()
        reveal("routine_edit").assertIsNotEnabled()
        compose.onNodeWithTag("exercise_page_back").performClick()
        reveal("routine_delete_progress").assertExists()
        response.complete(RoutineDelete.IN_USE)
        reveal("routine_delete_error").assertTextEquals(resources.getString(R.string.routine_delete_in_use))
        compose.runOnIdle { assertEquals(1, requests) }
    }

    private fun awaitRoutineNode(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(15_000) {
            try {
                reveal(tag)
                true
            } catch (_: AssertionError) {
                false
            }
        }
        return compose.onNodeWithTag(tag)
    }

    private val serverItems get() = items.joinToString(",", "[", "]") { item ->
        val goal = if (item.exerciseType == ExerciseType.PLANK) """"holdDurationMsPerSet":1000"""
            else """"repetitionsPerSet":3"""
        """{"routineItemId":"${item.routineItemId}","position":${item.position},"exerciseType":"${item.exerciseType}",
            "goal":{"setCount":1,$goal},"restAfterMs":${item.restAfterMs}}"""
    }
    private val serverTemplate get() = """{"templateId":1,"revision":0,"name":"기본 구성 예시","items":$serverItems}"""
    private val serverPersonal get() =
        """{"routineId":1,"revision":5,"name":"개인 복사본","sourceTemplateId":1,"sourceTemplateRevision":0,
            "items":$serverItems,"createdAt":"2026-11-11T00:00:00Z","updatedAt":"2026-11-11T00:00:00Z"}"""

    private fun serverPage(entry: String?): String {
        val count = if (entry == null) 0 else 1
        return """{"page":0,"size":20,"totalElements":$count,"totalPages":$count,"content":[${entry.orEmpty()}]}"""
    }

    private fun execution(status: RoutineExecutionStatus): RoutineExecution {
        val snapshot = RoutineExecutionSnapshot.create(1, 0, RoutineExecutionScope.ROUTINE, personal.name,
            items.map { RoutineSnapshotItem(it.routineItemId, it.routineItemId, it.position, it.position, it.goal, it.restAfterMs) })
        val closedAt = Instant.EPOCH.plusSeconds(2)
        val first = RoutineAttempt.create(uuid(11), Instant.EPOCH, 0,
            listOf(RoutineSetResult(1, RoutineSetStatus.COMPLETED, RoutinePerformance.Repetitions(3))), 10, closedAt)
        val terminal = status == RoutineExecutionStatus.PARTIALLY_COMPLETED
        val rows = listOf(RoutineItemProgress.create(uuid(1), RoutineItemStatus.COMPLETED, listOf(first)),
            RoutineItemProgress.create(uuid(2), RoutineItemStatus.SKIPPED),
            if (terminal) RoutineItemProgress.create(uuid(3), RoutineItemStatus.PARTIAL,
                listOf(RoutineAttempt.create(uuid(12), Instant.EPOCH, 0, recordId = 11, endedAt = closedAt)))
            else RoutineItemProgress.create(uuid(3), RoutineItemStatus.WAITING))
        return RoutineExecution.create(2, 1, 1, status, snapshot, rows,
            listOf(RoutineTimeSegment("initial", Instant.EPOCH, closedAt, 2000, status != RoutineExecutionStatus.RUNNING)),
            endedAt = closedAt.takeIf { terminal })
    }

    @Test fun executionDisplaysDomainRatiosAndReadOnlyRestResumeAndResults() {
        var value by mutableStateOf(execution(RoutineExecutionStatus.RUNNING))
        compose.setContent { ScareTheme { RoutineFlow({}, execution = value) } }
        reveal("routine_execution").performClick()
        reveal("routine_progress").assertTextEquals("진행률 2/3 (67%)")
        reveal("routine_achievement").assertTextEquals("달성률 1/3 (33%)")
        reveal("routine_start_item").assertIsNotEnabled()
        compose.onNodeWithTag("routine_body").performScrollToNode(hasText("운동 사이 휴식 · 설정 12초"))
        compose.runOnIdle { value = execution(RoutineExecutionStatus.SUSPENDED) }
        reveal("routine_resume").assertIsNotEnabled()
        compose.runOnIdle { value = execution(RoutineExecutionStatus.PARTIALLY_COMPLETED) }
        reveal("routine_progress").assertTextEquals("진행률 3/3 (100%)")
        reveal("routine_achievement").assertTextEquals("달성률 1/3 (33%)")
        compose.onNodeWithTag("routine_resume").assertDoesNotExist()
        reveal("routine_execution_item_3").assertIsDisplayed()
    }

    @Test fun smallScreenWithLargeFontCanReachEditorActions() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                RoutineFlow({}, modifier = Modifier.width(320.dp).height(500.dp))
            }
        } }
        reveal("routine_create").performClick()
        reveal("routine_add_PLANK").performClick()
        reveal("routine_draft_1_target").assertIsDisplayed()
        reveal("routine_cancel").assertIsDisplayed().performClick()
        compose.onNodeWithTag("routine_keep_editing").assertIsDisplayed()
    }
}
