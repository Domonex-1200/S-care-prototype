package com.scare.app.routine

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.session.PlankWorkoutGoal
import com.scare.app.session.RepetitionWorkoutGoal
import java.util.Collections

internal fun <T> frozen(values: List<T>): List<T> = Collections.unmodifiableList(ArrayList(values))
internal fun requireKey(value: String) { require(value.matches(Regex("[A-Za-z0-9._:-]{1,128}"))) }
internal fun requireUuid(value: String) {
    require(value.matches(Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")))
}
internal fun requireRoutineName(value: String) {
    require(value.isNotBlank() && value.length <= 100 && value == value.trim { Character.isWhitespace(it) } && value.none { it.isISOControl() })
}

/** Reuses existing validated per-exercise goals. No second rep/hold validation policy. */
sealed interface RoutineGoal {
    val exerciseType: ExerciseType
    val setCount: Int
    val targetPerSet: Long
    data class Repetition(val value: RepetitionWorkoutGoal) : RoutineGoal {
        override val exerciseType get() = value.exerciseType
        override val setCount get() = value.setCount
        override val targetPerSet get() = value.repetitionsPerSet.toLong()
    }
    data class Hold(val value: PlankWorkoutGoal) : RoutineGoal {
        override val exerciseType get() = ExerciseType.PLANK
        override val setCount get() = value.setCount
        override val targetPerSet get() = value.holdDurationMsPerSet
    }
}

data class RoutineItem(val routineItemId: String, val position: Int, val goal: RoutineGoal, val restAfterMs: Long) {
    init { requireUuid(routineItemId); require(position > 0 && restAfterMs >= 0) }
    val exerciseType get() = goal.exerciseType
}
data class RoutineTemplateOrigin(val templateId: Long, val revision: Long) {
    init { require(templateId > 0 && revision >= 0) }
}

/** A server-owned personal definition. A copied template retains provenance, not a mutable template reference. */
@ConsistentCopyVisibility
data class RoutineDefinition private constructor(val routineId: Long, val revision: Long, val name: String,
    val items: List<RoutineItem>, val sourceTemplate: RoutineTemplateOrigin?) {
    init {
        require(routineId > 0 && revision >= 0); requireRoutineName(name)
        require(items.size in 1..100 && items.map { it.position } == (1..items.size).toList())
        require(items.map { it.routineItemId }.distinct().size == items.size)
    }
    companion object {
        fun create(routineId: Long, revision: Long, name: String, items: List<RoutineItem>,
            sourceTemplate: RoutineTemplateOrigin? = null) = RoutineDefinition(routineId, revision, name, frozen(items), sourceTemplate)
    }
}

enum class RoutineExecutionScope { ROUTINE, ITEM }
data class RoutineSnapshotItem(val executionItemId: String, val sourceRoutineItemId: String,
    val sourcePosition: Int, val position: Int, val goal: RoutineGoal, val restAfterMs: Long) {
    init { requireUuid(executionItemId); requireUuid(sourceRoutineItemId); require(sourcePosition > 0 && position > 0 && restAfterMs >= 0) }
    val exerciseType get() = goal.exerciseType
}

/** IDs/contents are supplied by the server response, never generated from a local definition. R06/R16. */
@ConsistentCopyVisibility
data class RoutineExecutionSnapshot private constructor(val schemaVersion: Int, val sourceRoutineId: Long,
    val sourceRoutineRevision: Long, val scope: RoutineExecutionScope, val name: String, val items: List<RoutineSnapshotItem>) {
    init {
        require(schemaVersion == 1 && sourceRoutineId > 0 && sourceRoutineRevision >= 0); requireRoutineName(name)
        require(items.size in 1..100 && items.map { it.position } == (1..items.size).toList())
        require(items.map { it.executionItemId }.distinct().size == items.size)
        require(items.map { it.sourceRoutineItemId }.distinct().size == items.size)
        require(items.map { it.sourcePosition }.distinct().size == items.size)
        require(scope != RoutineExecutionScope.ITEM || items.size == 1)
        require(scope != RoutineExecutionScope.ROUTINE || items.all { it.sourcePosition == it.position })
    }
    companion object {
        fun create(sourceRoutineId: Long, sourceRoutineRevision: Long, scope: RoutineExecutionScope, name: String,
            items: List<RoutineSnapshotItem>, schemaVersion: Int = 1) = RoutineExecutionSnapshot(schemaVersion,
            sourceRoutineId, sourceRoutineRevision, scope, name, frozen(items))
    }
}


/** Published server template; copying is a later API operation, not local server-ID generation. */
@ConsistentCopyVisibility
data class RoutineTemplate private constructor(val templateId: Long, val revision: Long, val name: String,
    val items: List<RoutineItem>) {
    init {
        require(templateId > 0 && revision >= 0); requireRoutineName(name)
        require(items.size in 1..100 && items.map { it.position } == (1..items.size).toList())
        require(items.map { it.routineItemId }.distinct().size == items.size)
    }
    companion object {
        fun create(templateId: Long, revision: Long, name: String, items: List<RoutineItem>) =
            RoutineTemplate(templateId, revision, name, frozen(items))
    }
}
