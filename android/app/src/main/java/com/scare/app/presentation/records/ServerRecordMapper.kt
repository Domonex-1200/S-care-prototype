package com.scare.app.presentation.records

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.mapper.StoredExerciseRecord
import com.scare.app.data.mapper.StoredPoseMeasurements
import com.scare.app.ui.records.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Server fields only. Missing set/goal/posture/status data stays absent. */
internal fun StoredExerciseRecord.toRecordsUi(zone: ZoneId): WorkoutRecordUiModel {
    val local = startedAt.atZone(zone)
    val measurements = poseMeasurements?.let { StoredPoseMeasurements.read(it, exerciseType.name) }
    val sets = sessionDetails?.sets?.map { set ->
        RecordSetUiModel(set.setNumber,
            if (exerciseType == ExerciseType.PLANK) RecordPerformance.HoldMilliseconds(requireNotNull(set.holdDurationMs))
            else RecordPerformance.Repetitions(requireNotNull(set.repetitionCount), sessionDetails.goal?.repetitionsPerSet),
            repetitions = measurements?.repetitions.orEmpty().filter { it.setNumber == set.setNumber }.map {
                RecordRepetitionUiModel(it.repetitionNumber, measurement = it)
            }, holdMeasurement = measurements?.holds?.firstOrNull { it.setNumber == set.setNumber })
    }.orEmpty()
    return WorkoutRecordUiModel(recordId.toString(), exerciseType, local.toLocalDate(),
        local.format(DateTimeFormatter.ofPattern("HH:mm")),
        if (sessionDetails?.endReason == "PARTIAL_RECORD_SAVED") "일부 완료" else null,
        if (exerciseType == ExerciseType.PLANK)
            RecordPerformance.HoldMilliseconds(requireNotNull(holdDurationMs))
        else RecordPerformance.Repetitions(requireNotNull(repetitionCount)),
        sessionDetails?.sets?.count { it.status == "COMPLETED" }, durationMs, sets = sets,
        score = score, feedbackCodes = feedbackCodes, poseTrend = poseTrend,
        goal = sessionDetails?.goal, timing = sessionDetails?.timing)
}
