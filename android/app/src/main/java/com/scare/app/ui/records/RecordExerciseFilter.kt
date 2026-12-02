package com.scare.app.ui.records

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.theme.*

@Composable
internal fun RecordExerciseFilter(selectedExercise: ExerciseType?, onSelect: (ExerciseType?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(R.string.records_filter_label)
    Box(Modifier.fillMaxWidth()) {
        Surface(onClick = { expanded = true }, color = ScareSurfaceRaised,
            shape = RoundedCornerShape(ScareRadius.Control),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("records_filters")) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(label, color = ScareTextMuted, style = ScareCaption)
                    Text(exerciseFilterLabel(selectedExercise), color = ScareText, style = ScareBody)
                }
                Text(if (expanded) "▴" else "▾", color = ScarePrimary, modifier = Modifier.clearAndSetSemantics {})
            }
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, containerColor = ScareSurfaceRaised) {
            (listOf(null) + ExerciseType.entries).forEach { type ->
                val active = type == selectedExercise
                DropdownMenuItem(
                    text = { Text(exerciseFilterLabel(type), color = if (active) ScarePrimary else ScareText) },
                    onClick = {
                        expanded = false
                        onSelect(type)
                    },
                    modifier = Modifier.testTag("records_filter_${type?.name ?: "ALL"}").semantics { selected = active },
                )
            }
        }
    }
}

@Composable
private fun exerciseFilterLabel(type: ExerciseType?) =
    stringResource(type?.let(::exerciseTitleResource) ?: R.string.records_filter_all)
