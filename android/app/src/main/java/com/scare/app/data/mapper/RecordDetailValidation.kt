package com.scare.app.data.mapper

import com.scare.app.data.remote.ExerciseRecordResponse

/** Reject corrupt detail responses before they become a saved result or a screen model. */
internal object RecordDetailValidation {
    fun validate(record: ExerciseRecordResponse) {
        val details = record.sessionDetails
        if (details == null) {
            require(record.poseMeasurements == null)
            return
        }
        require(details.schemaVersion == 1)
        details.timing?.let {
            require(it.elapsedMs == record.durationMs && it.activeMs in 0..it.activeWithRestMs &&
                it.activeWithRestMs <= it.elapsedMs)
        }
        require(details.endReason == null || details.endReason in setOf("GOAL_COMPLETED", "PARTIAL_RECORD_SAVED"))
        val hold = record.exerciseType == "PLANK"
        val goal = details.goal
        goal?.let {
            require(it.setCount > 0)
            if (hold) require(it.repetitionsPerSet == null && it.holdDurationMsPerSet != null && it.holdDurationMsPerSet > 0)
            else require(it.holdDurationMsPerSet == null && it.repetitionsPerSet != null && it.repetitionsPerSet > 0)
        }
        val sets = details.sets
        if (sets == null) {
            require(details.endReason != "GOAL_COMPLETED" && record.poseMeasurements == null)
            return
        }
        require(goal == null || sets.size <= goal.setCount)
        var total = 0L
        sets.forEachIndexed { index, set ->
            require(set.setNumber == index + 1 && set.status in setOf("COMPLETED", "PARTIAL"))
            require(set.status != "PARTIAL" || index == sets.lastIndex)
            val actual = if (hold) {
                require(set.repetitionCount == null)
                requireNotNull(set.holdDurationMs)
            } else {
                require(set.holdDurationMs == null)
                requireNotNull(set.repetitionCount).toLong()
            }
            require(actual >= 0)
            goal?.let {
                val target = if (hold) requireNotNull(it.holdDurationMsPerSet) else requireNotNull(it.repetitionsPerSet).toLong()
                require(if (set.status == "COMPLETED") actual >= target else actual < target)
            }
            total = Math.addExact(total, actual)
        }
        require(total == if (hold) record.holdDurationMs else record.repetitionCount?.toLong())
        val completed = goal != null && sets.count { it.status == "COMPLETED" } == goal.setCount
        require(details.endReason != "GOAL_COMPLETED" || completed)
        require(details.endReason != "PARTIAL_RECORD_SAVED" || !completed)
        record.poseMeasurements?.let { measurements ->
            val parsed = StoredPoseMeasurements.read(measurements, record.exerciseType)
            parsed.repetitions.forEach { rep ->
                require(rep.setNumber in 1..sets.size)
                require(rep.repetitionNumber in 1..requireNotNull(sets[rep.setNumber - 1].repetitionCount))
            }
            parsed.holds.forEach { set ->
                require(set.setNumber in 1..sets.size)
                require(set.acceptedHoldMs == sets[set.setNumber - 1].holdDurationMs)
            }
        }
    }
}
