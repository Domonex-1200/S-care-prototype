package com.scare.app.ui.exercise

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.presentation.navigation.ExerciseResultSnapshot
import com.scare.app.session.RepetitionPoseMeasurement
import com.scare.app.session.HoldSetPoseMeasurement
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareHeadingMedium
import com.scare.app.ui.theme.ScareText

@Composable
internal fun ExercisePoseMeasurements(result: ExerciseResultSnapshot) {
    if (result.repetitionPoseMeasurements.isEmpty() && result.holdPoseMeasurements.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val repetitionSets = remember(result.repetitionPoseMeasurements) {
        result.repetitionPoseMeasurements.groupBy { it.setNumber }
    }
    val firstMeasurement = remember(result.repetitionPoseMeasurements) {
        result.repetitionPoseMeasurements.preferredRepetition()
    }
    var selectedSet by rememberSaveable { mutableStateOf(firstMeasurement?.setNumber) }
    var selectedRep by rememberSaveable { mutableStateOf(firstMeasurement?.repetitionNumber) }
    TextButton(onClick = {
        if (!open && selectedRep == null) {
            val selection = repetitionSets[selectedSet]?.preferredRepetition() ?: firstMeasurement
            selectedSet = selection?.setNumber
            selectedRep = selection?.repetitionNumber
        }
        open = !open
    }) {
        Text(stringResource(if (open) R.string.pose_measurements_hide else R.string.pose_measurements_show))
    }
    if (!open) return

    for ((number, repetitions) in repetitionSets) {
        TextButton(onClick = {
            val selection = if (selectedSet == number) null else repetitions.preferredRepetition()
            selectedSet = selection?.setNumber
            selectedRep = selection?.repetitionNumber
        }) { Text(stringResource(R.string.pose_measurements_set, number)) }
        if (selectedSet == number) {
            for (rep in repetitions) {
                TextButton(onClick = { selectedRep = rep.repetitionNumber.takeUnless { it == selectedRep } }) {
                    Text(stringResource(R.string.pose_measurements_rep, rep.repetitionNumber))
                }
                if (selectedRep == rep.repetitionNumber) RepetitionAngleDetails(rep)
            }
        }
    }
    for (set in result.holdPoseMeasurements) {
        Text(stringResource(R.string.pose_measurements_set, set.setNumber), color = ScareText, style = ScareHeadingMedium)
        HoldAngleDetails(set)
    }
}

@Composable
internal fun HoldAngleDetails(set: HoldSetPoseMeasurement) {
    Column {
        for ((angle, range) in set.ranges) {
            MeasurementText(stringResource(R.string.pose_measurements_range,
                stringResource(angle.label()), range.minDegrees, range.maxDegrees))
        }
    }
}

private fun List<RepetitionPoseMeasurement>.preferredRepetition(): RepetitionPoseMeasurement? =
    firstOrNull { rep ->
        rep.start?.angles?.isNotEmpty() == true ||
            rep.deepest?.angles?.isNotEmpty() == true ||
            rep.end?.angles?.isNotEmpty() == true
    } ?: firstOrNull()

@Composable
internal fun RepetitionAngleDetails(rep: RepetitionPoseMeasurement) {
    Column {
        Sample(R.string.pose_measurements_start, rep.start)
        Sample(R.string.pose_measurements_deepest, rep.deepest)
        Sample(R.string.pose_measurements_end, rep.end)
        if (rep.incomplete) MeasurementText(stringResource(R.string.pose_measurements_incomplete))
    }
}

@Composable
private fun Sample(title: Int, sample: PoseAngleSample?) {
    MeasurementText(stringResource(title))
    if (sample == null || sample.angles.isEmpty()) {
        MeasurementText(stringResource(R.string.pose_measurements_missing))
    }
    else for ((angle, degrees) in sample.angles) {
        MeasurementText(stringResource(R.string.pose_measurements_angle, stringResource(angle.label()), degrees))
    }
}

@Composable
private fun MeasurementText(value: String) {
    Text(value, color = ScareText, style = ScareCaption)
}

private fun PoseAngle.label() = when (this) {
    PoseAngle.KNEE -> R.string.pose_angle_knee
    PoseAngle.LEFT_KNEE -> R.string.pose_angle_left_knee
    PoseAngle.RIGHT_KNEE -> R.string.pose_angle_right_knee
    PoseAngle.HIP -> R.string.pose_angle_hip
    PoseAngle.TRUNK_INCLINATION -> R.string.pose_angle_trunk
    PoseAngle.SHANK_INCLINATION -> R.string.pose_angle_shank
    PoseAngle.ELBOW -> R.string.pose_angle_elbow
    PoseAngle.BODY_ALIGNMENT -> R.string.pose_angle_body
    PoseAngle.FRONT_KNEE_INWARD -> R.string.pose_angle_front_inward
    PoseAngle.FRONT_KNEE_DIFFERENCE -> R.string.pose_angle_front_difference
}
