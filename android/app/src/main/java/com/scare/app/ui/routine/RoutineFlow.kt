package com.scare.app.ui.routine

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.data.repository.RoutineDelete
import com.scare.app.data.repository.RoutineRead
import com.scare.app.data.repository.RoutineReadProblem
import com.scare.app.data.repository.RoutineSave
import com.scare.app.presentation.routine.*
import com.scare.app.routine.RoutineDefinition
import com.scare.app.routine.RoutineExecution
import com.scare.app.routine.RoutineItem
import com.scare.app.routine.RoutineGoal
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.exercise.ExercisePageHeading
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.theme.*
import kotlinx.coroutines.launch

private sealed interface RoutinePage {
    data object ListPage : RoutinePage
    data class Detail(val listing: RoutineListing) : RoutinePage
    data class Edit(val source: RoutineListing?) : RoutinePage
    data object Execution : RoutinePage
}

/** Renders confirmed routine data and routes editor actions. */
@Composable
internal fun RoutineFlow(onExit: () -> Unit, modifier: Modifier = Modifier,
    catalog: RoutineCatalog = RoutineCatalog.Unavailable, execution: RoutineExecution? = null,
    onRefresh: (() -> Unit)? = null,
    onRetryTemplates: (() -> Unit)? = null,
    onRetryPersonal: (() -> Unit)? = null,
    loadDetail: (suspend (RoutineListing) -> RoutineRead<RoutineListing>)? = null,
    saveRoutine: (suspend (RoutineDraft) -> RoutineSave)? = null,
    deleteRoutine: (suspend (RoutineDefinition) -> RoutineDelete)? = null
) {
    var page by remember { mutableStateOf<RoutinePage>(RoutinePage.ListPage) }
    var confirmation by remember { mutableStateOf<Int?>(null) }
    val browseScroll = rememberLazyListState()
    val browse = { page = RoutinePage.ListPage }
    val edit: (RoutineListing?) -> Unit = { listing ->
        confirmation = null
        page = RoutinePage.Edit(listing)
    }
    when (val route = page) {
        RoutinePage.ListPage -> {
            BackHandler(onBack = onExit)
            RoutineScaffold(R.string.routine_title, onExit, modifier, browseScroll) {
                confirmation?.let { message ->
                    item {
                        val tag = if (message == R.string.routine_delete_success) "routine_delete_success" else "routine_save_success"
                        RoutineText(message, Modifier.testTag(tag))
                    }
                }
                item { RoutineButton(R.string.routine_create, "routine_create", { edit(null) }) }
                item { RoutineButton(R.string.routine_execution, "routine_execution", { page = RoutinePage.Execution }) }
                if (onRefresh != null && (catalog is RoutineCatalog.Content || catalog == RoutineCatalog.Empty)) {
                    item { RoutineButton(R.string.routine_refresh, "routine_refresh", onRefresh) }
                }
                when (catalog) {
                    RoutineCatalog.Loading -> item { CircularProgressIndicator(Modifier.testTag("routine_loading"), color = ScarePrimary)
                        RoutineText(R.string.routine_loading) }
                    RoutineCatalog.Empty -> item { RoutineText(R.string.routine_empty, Modifier.testTag("routine_empty")) }
                    RoutineCatalog.Error -> item { RoutineText(R.string.routine_error, Modifier.testTag("routine_error")) }
                    RoutineCatalog.Unavailable -> item { RoutineText(R.string.routine_unavailable, Modifier.testTag("routine_unavailable")) }
                    RoutineCatalog.Unauthenticated -> item {
                        RoutineText(R.string.routine_auth_required, Modifier.testTag("routine_unauthenticated"))
                    }
                    is RoutineCatalog.Groups -> {
                        routineGroup(R.string.routine_templates, "template", catalog.templates, onRetryTemplates,
                            { RoutineListing.Template(it) }, { it.templateId }) { page = RoutinePage.Detail(it) }
                        routineGroup(R.string.routine_personal, "personal", catalog.personal, onRetryPersonal,
                            { RoutineListing.Personal(it) }, { it.routineId }) { page = RoutinePage.Detail(it) }
                    }
                    is RoutineCatalog.Content -> {
                        routineGroup(R.string.routine_templates, "template", RoutineRead.Success(catalog.templates), null,
                            { RoutineListing.Template(it) }, { it.templateId }) { page = RoutinePage.Detail(it) }
                        routineGroup(R.string.routine_personal, "personal", RoutineRead.Success(catalog.personal), null,
                            { RoutineListing.Personal(it) }, { it.routineId }) { page = RoutinePage.Detail(it) }
                    }
                }
            }
        }
        is RoutinePage.Detail -> key(route.listing) {
            val deleted = {
                confirmation = R.string.routine_delete_success
                browse()
            }
            if (loadDetail == null) {
                RoutineDetail(route.listing, browse, { edit(route.listing) }, modifier, deleteRoutine, deleted)
            } else {
                LoadedRoutineDetail(route.listing, loadDetail, browse, edit, modifier, deleteRoutine, deleted)
            }
        }
        is RoutinePage.Edit -> RoutineEditor(route.source, {
            page = route.source?.let { RoutinePage.Detail(it) } ?: RoutinePage.ListPage
        }, modifier, save = saveRoutine, onSaved = {
            confirmation = if (route.source is RoutineListing.Template) R.string.routine_copy_success else R.string.routine_save_success
            browse()
        })
        RoutinePage.Execution -> {
            BackHandler(onBack = browse)
            RoutineExecutionPage(execution, browse, modifier)
        }
    }
}

private fun <T> LazyListScope.routineGroup(
    title: Int,
    tag: String,
    result: RoutineRead<List<T>>?,
    retry: (() -> Unit)?,
    listing: (T) -> RoutineListing,
    id: (T) -> Long,
    open: (RoutineListing) -> Unit
) {
    item(key = "routine_heading_$tag") { RoutineSection(title) }
    when (result) {
        null -> item { RoutineText(R.string.routine_loading, Modifier.testTag("routine_${tag}_loading")) }
        is RoutineRead.Failure -> item {
            RoutineText(result.problem.message(), Modifier.testTag("routine_${tag}_error"))
            if (retry != null) RoutineButton(R.string.routine_retry, "routine_${tag}_retry", retry)
        }
        is RoutineRead.Success -> {
            if (result.value.isEmpty()) item { RoutineText(R.string.routine_group_empty, Modifier.testTag("routine_${tag}_empty")) }
            items(result.value, key = { "routine_${tag}_${id(it)}" }) { model ->
                val entry = listing(model)
                RoutineListCard(entry, "routine_${tag}_${id(model)}") { open(entry) }
            }
        }
    }
}

private fun RoutineReadProblem.message(): Int = when (this) {
    RoutineReadProblem.UNAUTHENTICATED -> R.string.routine_auth_required
    RoutineReadProblem.NETWORK -> R.string.routine_network_error
    RoutineReadProblem.SERVER -> R.string.routine_server_error
    RoutineReadProblem.INVALID_RESPONSE -> R.string.routine_invalid_response
    RoutineReadProblem.UNAVAILABLE -> R.string.routine_unavailable
    RoutineReadProblem.REJECTED -> R.string.routine_error
    RoutineReadProblem.PAGE_LIMIT -> R.string.routine_page_limit
    RoutineReadProblem.TIME_LIMIT -> R.string.routine_time_limit
}

@Composable
private fun LoadedRoutineDetail(
    listing: RoutineListing,
    load: suspend (RoutineListing) -> RoutineRead<RoutineListing>,
    back: () -> Unit,
    edit: (RoutineListing) -> Unit,
    modifier: Modifier,
    delete: (suspend (RoutineDefinition) -> RoutineDelete)?,
    onDeleted: () -> Unit
) {
    var retry by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<RoutineRead<RoutineListing>?>(null) }
    LaunchedEffect(retry) { result = load(listing) }
    when (val read = result) {
        is RoutineRead.Success -> RoutineDetail(read.value, back, { edit(read.value) }, modifier, delete, onDeleted)
        else -> {
            BackHandler(onBack = back)
            RoutineScaffold(R.string.routine_detail, back, modifier) {
                item {
                    if (read == null) {
                        CircularProgressIndicator(Modifier.testTag("routine_detail_loading"), color = ScarePrimary)
                        RoutineText(R.string.routine_loading)
                    } else if (read is RoutineRead.Failure) {
                        RoutineText(read.problem.message(), Modifier.testTag("routine_detail_error"))
                        RoutineButton(R.string.routine_retry, "routine_detail_retry", {
                            result = null
                            retry++
                        })
                    }
                }
            }
        }
    }
}

@Composable
internal fun RoutineScaffold(title: Int, onBack: () -> Unit, modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    Surface(modifier.fillMaxSize(), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
            Box(Modifier.padding(top = 8.dp)) { ExercisePageHeading(stringResource(title), onBack) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("routine_body"), state = state,
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(ScareSpacing.Medium), content = content)
        }
    }
}

@Composable
internal fun RoutineButton(label: Int, tag: String, action: () -> Unit, enabled: Boolean = true) =
    ScarePrimaryButton(stringResource(label), action, Modifier.fillMaxWidth().testTag(tag), enabled = enabled)

@Composable
internal fun RoutineText(label: Int, modifier: Modifier = Modifier) {
    Text(stringResource(label), modifier, color = ScareTextMuted, style = ScareBody)
}

@Composable
internal fun RoutineSection(label: Int) {
    Text(stringResource(label), color = ScarePrimary, style = ScareHeadingMedium)
}

@Composable
internal fun RoutineCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun routineGoalText(goal: RoutineGoal): String = when (goal) {
    is RoutineGoal.Repetition -> stringResource(R.string.routine_rep_goal, goal.value.repetitionsPerSet, goal.setCount)
    is RoutineGoal.Hold -> stringResource(R.string.routine_hold_goal, millisecondsInput(goal.value.holdDurationMsPerSet), goal.setCount)
}

@Composable
private fun RoutineListCard(listing: RoutineListing, tag: String, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().testTag(tag), color = ScareSurface,
        shape = RoundedCornerShape(ScareRadius.Card)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(listing.name, color = ScareText, style = ScareHeadingMedium)
            val summary = listing.items.take(4).map { stringResource(exerciseTitleResource(it.exerciseType)) }.joinToString(" → ")
            Text(stringResource(R.string.routine_item_count, listing.items.size), color = ScareTextMuted, style = ScareCaption)
            Text(if (listing.items.size > 4) stringResource(R.string.routine_more_items, summary, listing.items.size - 4) else summary,
                color = ScareText, style = ScareBody)
        }
    }
}

@Composable
internal fun RoutineItemSummary(item: RoutineItem) {
    Text(stringResource(R.string.routine_position, item.position, stringResource(exerciseTitleResource(item.exerciseType))),
        color = ScareText, style = ScareHeadingMedium)
    Text(routineGoalText(item.goal), color = ScareText, style = ScareBody)
    Text(stringResource(R.string.routine_rest_value, millisecondsInput(item.restAfterMs)), color = ScareTextMuted)
}

@Composable
private fun RoutineDetail(
    listing: RoutineListing, back: () -> Unit, edit: () -> Unit, modifier: Modifier,
    delete: (suspend (RoutineDefinition) -> RoutineDelete)?,
    onDeleted: () -> Unit
) {
    val personal = (listing as? RoutineListing.Personal)?.value
    var deleteRequested by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteProblem by remember { mutableStateOf<RoutineDelete?>(null) }
    val scope = rememberCoroutineScope()
    val backWhenIdle: () -> Unit = { if (!deleting) back() }
    val canDelete = !deleting && when (deleteProblem) {
        RoutineDelete.CONFLICT, RoutineDelete.NOT_FOUND, RoutineDelete.OUTCOME_UNKNOWN -> false
        else -> true
    }
    BackHandler(enabled = !deleteRequested, onBack = backWhenIdle)
    RoutineScaffold(R.string.routine_detail, backWhenIdle, modifier) {
        item {
            RoutineCard {
                RoutineSection(if (listing is RoutineListing.Template) R.string.routine_templates else R.string.routine_personal)
                Text(listing.name, color = ScareText, style = ScareHeadingLarge)
                if (listing is RoutineListing.Personal && listing.value.sourceTemplate != null) RoutineText(R.string.routine_copy_origin)
            }
        }
        items(listing.items, key = { it.routineItemId }) { item ->
            RoutineCard(Modifier.testTag("routine_detail_item_${item.position}")) {
                RoutineItemSummary(item)
                RoutineButton(R.string.routine_run_item, "routine_run_item_${item.position}", {}, enabled = false)
            }
        }
        item { RoutineText(R.string.routine_run_unavailable)
            RoutineButton(R.string.routine_run_all, "routine_run_all", {}, enabled = false) }
        item {
            if (listing is RoutineListing.Template) RoutineButton(R.string.routine_copy, "routine_copy", edit)
            else {
                RoutineButton(R.string.routine_edit, "routine_edit", edit, enabled = !deleting &&
                    deleteProblem != RoutineDelete.OUTCOME_UNKNOWN && deleteProblem != RoutineDelete.NOT_FOUND)
                if (deleting) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().testTag("routine_delete_progress"), color = ScarePrimary)
                    RoutineText(R.string.routine_deleting)
                }
                deleteProblem?.message()?.let { RoutineText(it, Modifier.testTag("routine_delete_error")) }
                TextButton({ deleteRequested = true }, Modifier.testTag("routine_delete"), enabled = canDelete) {
                    Text(stringResource(R.string.routine_delete), color = if (canDelete) ScareError else ScareTextMuted)
                }
            }
        }
    }
    if (deleteRequested && personal != null) {
        AlertDialog(
            onDismissRequest = { deleteRequested = false },
            title = { Text(stringResource(R.string.routine_delete)) },
            text = { Text(if (delete == null) stringResource(R.string.routine_delete_unavailable)
                else stringResource(R.string.routine_delete_confirm, personal.name)) },
            confirmButton = {
                TextButton({
                    if (!deleteRequested || !canDelete) return@TextButton
                    deleteRequested = false
                    if (delete != null) {
                        deleting = true
                        deleteProblem = null
                        scope.launch {
                            try {
                                val result = delete(personal)
                                if (result == RoutineDelete.DELETED) onDeleted() else deleteProblem = result
                            } finally {
                                deleting = false
                            }
                        }
                    }
                }, Modifier.testTag("routine_delete_confirm")) {
                    Text(stringResource(if (delete == null) R.string.routine_close else R.string.routine_delete_action),
                        color = if (delete == null) ScareText else ScareError)
                }
            },
            dismissButton = if (delete == null) null else ({
                TextButton({ deleteRequested = false }, Modifier.testTag("routine_delete_cancel")) {
                    Text(stringResource(R.string.routine_cancel))
                }
            })
        )
    }
}

private fun RoutineDelete.message(): Int? = when (this) {
    RoutineDelete.DELETED -> null
    RoutineDelete.UNAUTHENTICATED -> R.string.routine_auth_required
    RoutineDelete.UNAVAILABLE -> R.string.routine_delete_unavailable
    RoutineDelete.REJECTED -> R.string.routine_delete_rejected
    RoutineDelete.CONFLICT -> R.string.routine_save_conflict
    RoutineDelete.IN_USE -> R.string.routine_delete_in_use
    RoutineDelete.NOT_FOUND -> R.string.routine_delete_not_found
    RoutineDelete.OUTCOME_UNKNOWN -> R.string.routine_delete_unknown
}
