package com.scare.app.ui.routine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.scare.app.data.repository.RoutineDelete
import com.scare.app.data.repository.RoutineRead
import com.scare.app.data.repository.RoutineReadProblem
import com.scare.app.data.repository.RoutineRepository
import com.scare.app.data.repository.RoutineSave
import com.scare.app.data.repository.RoutineSaveProblem
import com.scare.app.presentation.routine.RoutineCatalog
import com.scare.app.presentation.routine.RoutineListing
import com.scare.app.routine.RoutineDefinition
import com.scare.app.routine.RoutineTemplate

@Composable
internal fun ConnectedRoutineFlow(repository: RoutineRepository, onExit: () -> Unit, modifier: Modifier) {
    val revision = repository.authContextRevision.collectAsState().value
    key(repository, revision) {
        var templateRequest by remember { mutableIntStateOf(0) }
        var personalRequest by remember { mutableIntStateOf(0) }
        var templates by remember { mutableStateOf<RoutineRead<List<RoutineTemplate>>?>(null) }
        var personal by remember { mutableStateOf<RoutineRead<List<RoutineDefinition>>?>(null) }
        var authRejected by remember { mutableStateOf(false) }

        fun rejectAuth() {
            authRejected = true
            templates = null
            personal = null
        }

        if (!authRejected) {
            LaunchedEffect(templateRequest) {
                val result = repository.templates(revision)
                if (!authRejected && repository.authContextRevision.value == revision) {
                    if (result.isUnauthenticated()) rejectAuth() else templates = result
                }
            }
            val personalVersion = personalRequest
            LaunchedEffect(personalVersion) {
                val result = repository.personal(revision)
                if (!authRejected && repository.authContextRevision.value == revision && personalRequest == personalVersion) {
                    if (result.isUnauthenticated()) rejectAuth() else personal = result
                }
            }
        }
        val retryTemplates = { templates = null; templateRequest++; Unit }
        val retryPersonal = { personal = null; personalRequest++; Unit }
        val catalog = if (authRejected) RoutineCatalog.Unauthenticated else catalogState(templates, personal)
        key(authRejected) {
            RoutineFlow(onExit, modifier, catalog = catalog, onRefresh = {
                retryTemplates()
                retryPersonal()
            }, onRetryTemplates = retryTemplates, onRetryPersonal = retryPersonal, loadDetail = { listing ->
                val result = when (listing) {
                    is RoutineListing.Personal -> when (val read = repository.personalDetail(revision, listing.value.routineId)) {
                        is RoutineRead.Success -> RoutineRead.Success(RoutineListing.Personal(read.value))
                        is RoutineRead.Failure -> read
                    }
                    is RoutineListing.Template -> when (val read = repository.templateDetail(revision, listing.value.templateId)) {
                        is RoutineRead.Success -> RoutineRead.Success(RoutineListing.Template(read.value))
                        is RoutineRead.Failure -> read
                    }
                }
                if (repository.authContextRevision.value != revision) {
                    RoutineRead.Failure(RoutineReadProblem.UNAUTHENTICATED)
                } else {
                    if (result.isUnauthenticated()) rejectAuth()
                    result
                }
            }, saveRoutine = if (authRejected) null else { draft ->
                val result = when (val source = draft.source) {
                    is RoutineListing.Template -> repository.copyTemplate(revision, source.value, draft.name)
                    is RoutineListing.Personal -> repository.save(revision, source.value.routineId, draft.toWriteRequest())
                    null -> repository.save(revision, null, draft.toWriteRequest())
                }
                if (repository.authContextRevision.value != revision || authRejected) {
                    RoutineSave.Failure(RoutineSaveProblem.UNAUTHENTICATED)
                } else {
                    when (result) {
                        is RoutineSave.Success -> retryPersonal()
                        is RoutineSave.Failure -> when (result.problem) {
                            RoutineSaveProblem.UNAUTHENTICATED -> rejectAuth()
                            RoutineSaveProblem.OUTCOME_UNKNOWN -> if (draft.source is RoutineListing.Template) retryPersonal()
                            RoutineSaveProblem.CONFLICT -> if (draft.source is RoutineListing.Template) retryTemplates()
                            else -> Unit
                        }
                    }
                    result
                }
            }, deleteRoutine = if (authRejected) null else { routine ->
                val result = repository.delete(revision, routine)
                if (repository.authContextRevision.value != revision || authRejected) {
                    RoutineDelete.UNAUTHENTICATED
                } else {
                    when (result) {
                        RoutineDelete.DELETED, RoutineDelete.CONFLICT, RoutineDelete.NOT_FOUND,
                        RoutineDelete.OUTCOME_UNKNOWN -> retryPersonal()
                        RoutineDelete.UNAUTHENTICATED -> rejectAuth()
                        else -> Unit
                    }
                    result
                }
            })
        }
    }
}

private fun RoutineRead<*>?.isUnauthenticated() =
    this is RoutineRead.Failure && problem == RoutineReadProblem.UNAUTHENTICATED

internal fun catalogState(
    templates: RoutineRead<List<RoutineTemplate>>?,
    personal: RoutineRead<List<RoutineDefinition>>?
): RoutineCatalog = when {
    templates.isUnauthenticated() || personal.isUnauthenticated() -> RoutineCatalog.Unauthenticated
    templates == null && personal == null -> RoutineCatalog.Loading
    templates is RoutineRead.Success && personal is RoutineRead.Success ->
        if (templates.value.isEmpty() && personal.value.isEmpty()) RoutineCatalog.Empty
        else RoutineCatalog.Content(templates.value, personal.value)
    else -> RoutineCatalog.Groups(templates, personal)
}
