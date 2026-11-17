package com.scare.app.routine

/** Client request identity is explicit. No execution/item IDs are minted here. */
data class RoutineStartRequest(val startKey: String, val routineId: Long, val routineRevision: Long,
    val scope: RoutineExecutionScope, val selectedRoutineItemId: String? = null) {
    init {
        requireKey(startKey); require(routineId > 0 && routineRevision >= 0)
        if (scope == RoutineExecutionScope.ITEM) requireUuid(requireNotNull(selectedRoutineItemId))
        else require(selectedRoutineItemId == null)
    }
}

/** Domain intents, not HTTP DTOs. The future adapter must supply validated server TimeReport data. */
sealed interface RoutineAction {
    data class StartItem(val executionItemId: String, val attemptId: String) : RoutineAction
    data class CheckpointSet(val executionItemId: String, val attemptId: String, val set: RoutineSetResult) : RoutineAction
    data class CompleteItem(val executionItemId: String, val attemptId: String, val report: RoutineSessionReport) : RoutineAction
    data class PartialItem(val executionItemId: String, val attemptId: String, val report: RoutineSessionReport) : RoutineAction
    data class SkipItem(val executionItemId: String) : RoutineAction
    data class Suspend(val report: RoutineSessionReport? = null) : RoutineAction
    data object Resume : RoutineAction
    data class Abort(val report: RoutineSessionReport? = null) : RoutineAction
    data object Finish : RoutineAction
}
data class RoutineCommand(val commandId: String, val executionId: Long, val expectedRevision: Long,
    val authorityVersion: Long, val action: RoutineAction) {
    init { requireKey(commandId); require(executionId > 0 && expectedRevision >= 0 && authorityVersion > 0) }
}
enum class RoutineDeliveryStatus { IN_FLIGHT, OUTCOME_UNKNOWN, REJECTED }
data class RoutinePendingCommand(val command: RoutineCommand, val delivery: RoutineDeliveryStatus)

internal fun RoutineExecution.validate(action: RoutineAction) {
    require(!isTerminal)
    if (status == RoutineExecutionStatus.SUSPENDED) require(action == RoutineAction.Resume || action is RoutineAction.Abort)
    else require(action != RoutineAction.Resume)
    fun item(id: String): RoutineItemProgress {
        requireUuid(id)
        return requireNotNull(currentItem).also { require(it.executionItemId == id) }
    }
    fun attempt(id: String, attemptId: String): RoutineAttempt {
        requireUuid(attemptId)
        return requireNotNull(item(id).openAttempt).also { require(it.attemptId == attemptId) }
    }
    fun report(value: RoutineSessionReport) {
        val open = requireNotNull(currentItem?.openAttempt)
        require(value.goal == currentSnapshotItem?.goal && value.startedAt == open.startedAt)
        // Every already confirmed set must survive finalization. A partial tail can increase.
        open.sets.forEach { previous ->
            val next = requireNotNull(value.sets.getOrNull(previous.setNumber - 1))
            require(if (previous.status == RoutineSetStatus.COMPLETED) next == previous
                else next.performance.amount >= previous.performance.amount)
        }
    }
    when (action) {
        is RoutineAction.StartItem -> {
            val current = item(action.executionItemId); require(current.openAttempt == null)
            requireUuid(action.attemptId); require(items.flatMap { it.attempts }.none { it.attemptId == action.attemptId })
        }
        is RoutineAction.CheckpointSet -> {
            val open = attempt(action.executionItemId, action.attemptId)
            action.set.validate(requireNotNull(currentSnapshotItem).goal, outgoing = true)
            require(action.set.setNumber <= open.sets.size + 1)
            val previous = open.sets.getOrNull(action.set.setNumber - 1)
            if (previous != null) require(if (previous.status == RoutineSetStatus.COMPLETED) previous == action.set
                else action.set.performance.amount >= previous.performance.amount)
            else require(open.sets.lastOrNull()?.status != RoutineSetStatus.PARTIAL)
        }
        is RoutineAction.CompleteItem -> { attempt(action.executionItemId, action.attemptId); report(action.report); require(action.report.goalCompleted) }
        is RoutineAction.PartialItem -> { attempt(action.executionItemId, action.attemptId); report(action.report); require(!action.report.goalCompleted) }
        is RoutineAction.SkipItem -> require(item(action.executionItemId).status == RoutineItemStatus.WAITING)
        is RoutineAction.Suspend -> action.report?.let { report(it) }
        is RoutineAction.Abort -> action.report?.let { report(it) }
        RoutineAction.Finish -> require(awaitingFinish)
        RoutineAction.Resume -> Unit
    }
}


/** A local check handle, never a server ID or credential. Only the newest handle may authorize this owner. */
class RoutineAuthorityCheck internal constructor(val executionId: Long, val revision: Long, val authorityVersion: Long)
