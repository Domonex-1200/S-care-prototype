package com.scare.app.presentation.routine

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.remote.RoutineWriteRequest
import com.scare.app.data.repository.RoutineRead
import com.scare.app.routine.RoutineDefinition
import com.scare.app.routine.RoutineGoal
import com.scare.app.routine.RoutineItem
import com.scare.app.routine.RoutineTemplate
import com.scare.app.routine.requireRoutineName
import com.scare.app.session.PlankWorkoutGoal
import com.scare.app.session.RepetitionWorkoutGoal
import java.math.BigDecimal

internal sealed interface RoutineCatalog {
    data object Loading : RoutineCatalog
    data object Empty : RoutineCatalog
    data object Error : RoutineCatalog
    data object Unavailable : RoutineCatalog
    data object Unauthenticated : RoutineCatalog
    data class Groups(
        val templates: RoutineRead<List<RoutineTemplate>>?,
        val personal: RoutineRead<List<RoutineDefinition>>?
    ) : RoutineCatalog
    data class Content(val templates: List<RoutineTemplate>, val personal: List<RoutineDefinition>) : RoutineCatalog
}

internal sealed interface RoutineListing {
    val name: String
    val items: List<RoutineItem>
    data class Template(val value: RoutineTemplate) : RoutineListing {
        override val name get() = value.name
        override val items get() = value.items
    }
    data class Personal(val value: RoutineDefinition) : RoutineListing {
        override val name get() = value.name
        override val items get() = value.items
    }
}

private val secondsPattern = Regex("[0-9]+([.][0-9]{1,3})?")
internal fun millisecondsInput(ms: Long): String = BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString()

private fun parseSeconds(text: String): Long? {
    if (text.length > 24 || !secondsPattern.matches(text)) return null
    return try {
        BigDecimal(text).movePointRight(3).longValueExact()
    } catch (_: ArithmeticException) { null }
}

internal data class RoutineDraftItem(
    val localKey: Long,
    val exerciseType: ExerciseType,
    val target: String = "",
    val sets: String = "",
    val restSeconds: String = "",
    val retainedRoutineItemId: String? = null
) {
    val goal: RoutineGoal? get() = try {
        val count = sets.toIntOrNull()
        when {
            count == null -> null
            exerciseType == ExerciseType.PLANK -> parseSeconds(target)?.let { RoutineGoal.Hold(PlankWorkoutGoal(it, count)) }
            else -> target.toIntOrNull()?.let { RoutineGoal.Repetition(RepetitionWorkoutGoal(exerciseType, it, count)) }
        }
    } catch (_: IllegalArgumentException) { null }
    val restAfterMs get() = parseSeconds(restSeconds)
}

/** Local input only. An editor key never becomes a server routine/item ID. */
internal data class RoutineDraft(
    val source: RoutineListing? = null,
    val name: String = "",
    val items: List<RoutineDraftItem> = emptyList(),
    private val nextKey: Long = 1
) {
    val nameValid get() = try { requireRoutineName(name); true } catch (_: IllegalArgumentException) { false }
    val canAdd get() = items.size < 100
    val isValid get() = nameValid && items.size in 1..100 && items.all { it.goal != null && it.restAfterMs != null }
    fun differsFrom(initial: RoutineDraft) = name != initial.name || items != initial.items

    fun toWriteRequest(): RoutineWriteRequest {
        require(isValid && source !is RoutineListing.Template)
        val revision = (source as? RoutineListing.Personal)?.value?.revision
        return RoutineWriteRequest(name, revision, items.map { item ->
            RoutineWriteRequest.Item(item.retainedRoutineItemId, requireNotNull(item.goal), requireNotNull(item.restAfterMs))
        })
    }

    fun add(type: ExerciseType) = if (!canAdd) this else copy(items = items + RoutineDraftItem(nextKey, type), nextKey = nextKey + 1)
    fun remove(key: Long) = copy(items = items.filterNot { it.localKey == key })
    fun update(key: Long, target: String? = null, sets: String? = null, rest: String? = null) = copy(items = items.map {
        if (it.localKey == key) it.copy(target = target ?: it.target, sets = sets ?: it.sets, restSeconds = rest ?: it.restSeconds) else it
    })
    fun move(key: Long, offset: Int): RoutineDraft {
        if (offset != -1 && offset != 1) return this
        val index = items.indexOfFirst { it.localKey == key }
        if (index < 0 || index + offset !in items.indices) return this
        return copy(items = items.toMutableList().apply { add(index + offset, removeAt(index)) })
    }
    companion object {
        fun from(source: RoutineListing): RoutineDraft = RoutineDraft(source, source.name, source.items.mapIndexed { index, item ->
            RoutineDraftItem(
                localKey = index + 1L,
                exerciseType = item.exerciseType,
                target = when (val goal = item.goal) {
                    is RoutineGoal.Repetition -> goal.value.repetitionsPerSet.toString()
                    is RoutineGoal.Hold -> millisecondsInput(goal.value.holdDurationMsPerSet)
                },
                sets = item.goal.setCount.toString(),
                restSeconds = millisecondsInput(item.restAfterMs),
                retainedRoutineItemId = item.routineItemId.takeIf { source is RoutineListing.Personal }
            )
        }, source.items.size + 1L)
    }
}
