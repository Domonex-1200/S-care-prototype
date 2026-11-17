package com.scare.app.ui.routine

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.repository.RoutineSave
import com.scare.app.data.repository.RoutineSaveProblem
import com.scare.app.presentation.routine.*
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.theme.*
import kotlinx.coroutines.launch

private enum class EditorDialog { DISCARD, SAVE_INTENT }

@Composable
internal fun RoutineEditor(
    source: RoutineListing?, onExit: () -> Unit, modifier: Modifier,
    save: (suspend (RoutineDraft) -> RoutineSave)? = null,
    onSaved: () -> Unit = onExit
) {
    val copyTemplate = (source as? RoutineListing.Template)?.value
    val initial = remember(source) { source?.let { RoutineDraft.from(it) } ?: RoutineDraft() }
    var draft by remember(initial) { mutableStateOf(initial) }
    var dialog by remember { mutableStateOf<EditorDialog?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveProblem by remember { mutableStateOf<RoutineSaveProblem?>(null) }
    val scope = rememberCoroutineScope()
    val saveBlocked = saveProblem == RoutineSaveProblem.OUTCOME_UNKNOWN || saveProblem == RoutineSaveProblem.CONFLICT
    val valid = if (copyTemplate != null) draft.nameValid else draft.isValid
    val canSave = valid && !saving && !saveBlocked && (save == null || copyTemplate != null || draft.differsFrom(initial))
    val submitLabel = when {
        save == null -> R.string.routine_review_save
        copyTemplate != null -> R.string.routine_copy_action
        else -> R.string.routine_save
    }
    val back: () -> Unit = {
        if (!saving) {
            if (draft.differsFrom(initial)) dialog = EditorDialog.DISCARD else onExit()
        }
    }
    BackHandler(enabled = dialog == null, onBack = back)
    val title = when (source) {
        is RoutineListing.Personal -> R.string.routine_edit
        is RoutineListing.Template -> R.string.routine_copy
        null -> R.string.routine_create
    }
    RoutineScaffold(title, back, modifier) {
        item {
            if (saveProblem != RoutineSaveProblem.OUTCOME_UNKNOWN) {
                RoutineText(when {
                    save == null -> R.string.routine_draft_notice
                    copyTemplate != null -> R.string.routine_copy_note
                    else -> R.string.routine_draft_unsaved
                })
            }
            RoutineField(R.string.routine_name, draft.name, { draft = draft.copy(name = it) }, "routine_name",
                error = draft.name.isNotEmpty() && !draft.nameValid, enabled = !saving)
        }
        if (copyTemplate != null) {
            items(copyTemplate.items, key = { it.routineItemId }) { item ->
                RoutineCard(Modifier.testTag("routine_copy_item_${item.position}")) { RoutineItemSummary(item) }
            }
        } else itemsIndexed(draft.items, key = { _, item -> item.localKey }) { index, item ->
            val prefix = "routine_draft_${item.localKey}"
            RoutineCard(Modifier.testTag(prefix)) {
                Text(stringResource(R.string.routine_position, index + 1, stringResource(exerciseTitleResource(item.exerciseType))),
                    color = ScareText, style = ScareHeadingMedium)
                val plank = item.exerciseType == ExerciseType.PLANK
                RoutineField(if (plank) R.string.routine_hold_input else R.string.routine_rep_input, item.target,
                    { draft = draft.update(item.localKey, target = it) }, "${prefix}_target",
                    if (plank) KeyboardType.Decimal else KeyboardType.Number, enabled = !saving)
                RoutineField(R.string.routine_sets_input, item.sets,
                    { draft = draft.update(item.localKey, sets = it) }, "${prefix}_sets", KeyboardType.Number, enabled = !saving)
                if (item.target.isNotEmpty() && item.sets.isNotEmpty() && item.goal == null)
                    RoutineText(R.string.routine_goal_invalid, Modifier.testTag("${prefix}_goal_error"))
                RoutineField(R.string.routine_rest_input, item.restSeconds,
                    { draft = draft.update(item.localKey, rest = it) }, "${prefix}_rest", KeyboardType.Decimal,
                    item.restSeconds.isNotEmpty() && item.restAfterMs == null, enabled = !saving)
                TextButton({ draft = draft.move(item.localKey, -1) }, Modifier.testTag("${prefix}_up"), enabled = !saving && index > 0) {
                    Text(stringResource(R.string.routine_move_up), color = if (index > 0) ScarePrimary else ScareTextMuted)
                }
                TextButton({ draft = draft.move(item.localKey, 1) }, Modifier.testTag("${prefix}_down"), enabled = !saving && index < draft.items.lastIndex) {
                    Text(stringResource(R.string.routine_move_down), color = if (index < draft.items.lastIndex) ScarePrimary else ScareTextMuted)
                }
                TextButton({ draft = draft.remove(item.localKey) }, Modifier.testTag("${prefix}_remove"), enabled = !saving) {
                    Text(stringResource(R.string.routine_remove_item), color = ScareError)
                }
            }
        }
        if (copyTemplate == null) {
            item { RoutineSection(R.string.routine_add_title) }
            ExerciseType.entries.forEach { type ->
                item(key = "add-${type.name}") {
                    OutlinedButton({ draft = draft.add(type) }, Modifier.fillMaxWidth().testTag("routine_add_${type.name}"),
                        enabled = !saving && draft.canAdd) {
                        Text(stringResource(exerciseTitleResource(type)), color = ScareText)
                    }
                }
            }
        }
        item {
            if (saving) {
                LinearProgressIndicator(Modifier.fillMaxWidth().testTag("routine_save_progress"), color = ScarePrimary)
                RoutineText(R.string.routine_saving)
            } else {
                saveProblem?.let { RoutineText(it.message(copyTemplate != null), Modifier.testTag("routine_save_error")) }
                if (!valid) RoutineText(if (copyTemplate == null) R.string.routine_draft_required else R.string.routine_name_required)
                else if (save == null) RoutineText(R.string.routine_save_unavailable)
            }
            RoutineButton(submitLabel, "routine_review_save", { dialog = EditorDialog.SAVE_INTENT }, canSave)
            TextButton(back, Modifier.testTag("routine_cancel"), enabled = !saving) {
                Text(stringResource(R.string.routine_cancel), color = ScareText)
            }
        }
    }
    dialog?.let { visible ->
        val discarding = visible == EditorDialog.DISCARD
        val title = when {
            discarding -> R.string.routine_discard_title
            else -> submitLabel
        }
        val message = when {
            discarding && saveProblem == RoutineSaveProblem.OUTCOME_UNKNOWN -> R.string.routine_discard_unknown_body
            discarding -> R.string.routine_discard_body
            save != null && copyTemplate != null -> R.string.routine_copy_confirm
            save != null -> R.string.routine_save_confirm
            else -> R.string.routine_save_unavailable
        }
        val confirm = when {
            discarding -> R.string.routine_discard
            save != null -> submitLabel
            else -> R.string.routine_close
        }
        AlertDialog(onDismissRequest = { dialog = null },
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(message)) },
            confirmButton = { TextButton({
                if (dialog != visible) return@TextButton
                dialog = null
                if (discarding) onExit()
                else if (save != null && !saving && canSave) {
                    val submitted = draft
                    saving = true
                    saveProblem = null
                    scope.launch {
                        try {
                            when (val result = save(submitted)) {
                                is RoutineSave.Success -> onSaved()
                                is RoutineSave.Failure -> saveProblem = result.problem
                            }
                        } finally {
                            saving = false
                        }
                    }
                }
            }, Modifier.testTag("routine_dialog_confirm")) {
                Text(stringResource(confirm))
            } },
            dismissButton = if (discarding || save != null) ({
                TextButton({ dialog = null }, Modifier.testTag("routine_keep_editing")) {
                    Text(stringResource(R.string.routine_keep_editing))
                }
            }) else null)
    }
}

private fun RoutineSaveProblem.message(copying: Boolean): Int = when (this) {
    RoutineSaveProblem.UNAUTHENTICATED -> R.string.routine_auth_required
    RoutineSaveProblem.UNAVAILABLE -> R.string.routine_save_unavailable
    RoutineSaveProblem.REJECTED -> R.string.routine_save_rejected
    RoutineSaveProblem.CONFLICT -> if (copying) R.string.routine_copy_conflict else R.string.routine_save_conflict
    RoutineSaveProblem.OUTCOME_UNKNOWN -> R.string.routine_save_unknown
}

@Composable
private fun RoutineField(label: Int, value: String, change: (String) -> Unit, tag: String,
    keyboard: KeyboardType = KeyboardType.Text, error: Boolean = false, enabled: Boolean = true) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag(tag), label = { Text(stringResource(label)) },
        singleLine = true, enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = keyboard), isError = error,
        supportingText = if (error) ({ Text(stringResource(R.string.routine_field_invalid)) }) else null,
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ScareText, unfocusedTextColor = ScareText,
            focusedBorderColor = ScarePrimary, unfocusedBorderColor = ScareDivider, focusedLabelColor = ScarePrimary,
            unfocusedLabelColor = ScareTextMuted, errorTextColor = ScareText))
}
