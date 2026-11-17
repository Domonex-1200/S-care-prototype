package com.scare.app.routine

import java.time.Instant
import java.time.Duration

/** Server execution/item states, independent of WorkoutSessionProgress. */
enum class RoutineExecutionStatus { RUNNING, SUSPENDED, COMPLETED, PARTIALLY_COMPLETED, ABORTED }
enum class RoutineItemStatus { WAITING, IN_PROGRESS, COMPLETED, SKIPPED, PARTIAL }
enum class RoutineSetStatus { COMPLETED, PARTIAL }
sealed interface RoutinePerformance {
    val amount: Long
    data class Repetitions(val count: Int) : RoutinePerformance {
        init { require(count >= 0) }
        override val amount get() = count.toLong()
    }
    data class Hold(val durationMs: Long) : RoutinePerformance {
        init { require(durationMs >= 0) }
        override val amount get() = durationMs
    }
}
data class RoutineSetResult(val setNumber: Int, val status: RoutineSetStatus, val performance: RoutinePerformance) {
    init { require(setNumber > 0) }
    internal fun validate(goal: RoutineGoal, outgoing: Boolean = false) {
        require(setNumber <= goal.setCount)
        require((goal is RoutineGoal.Hold) == (performance is RoutinePerformance.Hold))
        require(if (status == RoutineSetStatus.COMPLETED) performance.amount >= goal.targetPerSet
            else performance.amount < goal.targetPerSet)
        // Current server accepts >= target. Preserve observed values; never create local overflow.
        if (outgoing) require(performance.amount <= goal.targetPerSet)
    }
}

@ConsistentCopyVisibility
data class RoutineAttempt private constructor(val attemptId: String, val startedAt: Instant, val startedActiveMs: Long,
    val sets: List<RoutineSetResult>, val recordId: Long?, val endedAt: Instant?) {
    init {
        requireUuid(attemptId); require(startedActiveMs >= 0)
        require(sets.map { it.setNumber } == (1..sets.size).toList())
        require(sets.dropLast(1).all { it.status == RoutineSetStatus.COMPLETED })
        require((recordId == null) == (endedAt == null))
        require(recordId == null || recordId > 0)
        require(endedAt == null || !endedAt.isBefore(startedAt))
    }
    val isOpen get() = endedAt == null
    companion object {
        fun create(attemptId: String, startedAt: Instant, startedActiveMs: Long, sets: List<RoutineSetResult> = emptyList(),
            recordId: Long? = null, endedAt: Instant? = null) = RoutineAttempt(attemptId, startedAt, startedActiveMs, frozen(sets), recordId, endedAt)
    }
}
@ConsistentCopyVisibility
data class RoutineItemProgress private constructor(val executionItemId: String, val status: RoutineItemStatus,
    val attempts: List<RoutineAttempt>) {
    init {
        requireUuid(executionItemId)
        require(attempts.dropLast(1).none { it.isOpen })
        when (status) {
            RoutineItemStatus.WAITING, RoutineItemStatus.SKIPPED -> require(attempts.isEmpty())
            RoutineItemStatus.IN_PROGRESS -> require(attempts.isNotEmpty()) // Can have a sealed attempt after SUSPEND.
            RoutineItemStatus.COMPLETED, RoutineItemStatus.PARTIAL -> require(attempts.isNotEmpty() && !attempts.last().isOpen)
        }
    }
    val openAttempt get() = attempts.lastOrNull()?.takeIf { it.isOpen }
    companion object {
        fun create(executionItemId: String, status: RoutineItemStatus, attempts: List<RoutineAttempt> = emptyList()) =
            RoutineItemProgress(executionItemId, status, frozen(attempts))
    }
}

data class RoutineProgress(val processedItems: Int, val achievedItems: Int, val totalItems: Int) {
    init { require(totalItems > 0 && achievedItems in 0..processedItems && processedItems <= totalItems) }
    val progressRatio get() = processedItems.toDouble() / totalItems
    val achievementRatio get() = achievedItems.toDouble() / totalItems
}

data class RoutineTimeSegment(val segmentId: String, val startedAt: Instant, val reportedAt: Instant,
    val elapsedMs: Long, val closed: Boolean) {
    init {
        requireKey(segmentId); require(elapsedMs >= 0 && !reportedAt.isBefore(startedAt))
        require(Duration.between(startedAt, reportedAt) >= Duration.ofMillis(elapsedMs))
    }
}

/** Confirmed server projection only; constructors do not perform local exercise/record saves. */
@ConsistentCopyVisibility
data class RoutineExecution private constructor(val executionId: Long, val revision: Long, val authorityVersion: Long,
    val status: RoutineExecutionStatus, val snapshot: RoutineExecutionSnapshot, val items: List<RoutineItemProgress>,
    val timeSegments: List<RoutineTimeSegment>, val endedAt: Instant?) {
    val progress get() = RoutineProgress(items.count { it.status in processedStates },
        items.count { it.status == RoutineItemStatus.COMPLETED }, items.size)
    val isTerminal get() = status in terminalStates
    val currentItem get() = if (isTerminal) null else items.firstOrNull { it.status !in processedStates }
    val nextItem get() = currentItem?.let { current -> items.dropWhile { it != current }.drop(1).firstOrNull() }
    val currentSnapshotItem get() = currentItem?.let { current -> snapshot.items.first { it.executionItemId == current.executionItemId } }
    val awaitingFinish get() = status == RoutineExecutionStatus.RUNNING && currentItem == null
    val isResting get() = status == RoutineExecutionStatus.RUNNING && progress.processedItems > 0 && currentItem?.status == RoutineItemStatus.WAITING
    val restAfterPreviousMs: Long? get() = if (isResting) snapshot.items[currentSnapshotItem!!.position - 2].restAfterMs else null
    val activeDurationMs get() = timeSegments.fold(0L) { sum, segment -> Math.addExact(sum, segment.elapsedMs) }
    val hasOverTargetSets get() = items.indices.any { index -> items[index].attempts.any { attempt ->
        attempt.sets.any { it.performance.amount > snapshot.items[index].goal.targetPerSet } } }
    init {
        require(executionId > 0 && revision >= 0 && authorityVersion > 0)
        require(items.map { it.executionItemId } == snapshot.items.map { it.executionItemId })
        val boundary = items.indexOfFirst { it.status !in processedStates }.let { if (it < 0) items.size else it }
        require(items.drop(boundary + 1).all { it.status == RoutineItemStatus.WAITING })
        val attempts = items.flatMap { it.attempts }
        require(attempts.map { it.attemptId }.distinct().size == attempts.size)
        val recordIds = attempts.mapNotNull { it.recordId }
        require(recordIds.distinct().size == recordIds.size)
        require(timeSegments.isNotEmpty() && timeSegments.map { it.segmentId }.distinct().size == timeSegments.size)
        require(timeSegments.dropLast(1).all { it.closed })
        require(timeSegments.zipWithNext().all { (a, b) -> !b.startedAt.isBefore(a.reportedAt) })
        require(activeDurationMs >= 0)
        require((endedAt != null) == isTerminal)
        require(endedAt == null || endedAt == timeSegments.last().reportedAt)
        require(timeSegments.last().closed == (status != RoutineExecutionStatus.RUNNING))
        require(status == RoutineExecutionStatus.RUNNING || attempts.none { it.isOpen })
        require(status != RoutineExecutionStatus.COMPLETED || progress.achievedItems == items.size)
        require(status != RoutineExecutionStatus.PARTIALLY_COMPLETED || (progress.processedItems == items.size && progress.achievedItems < items.size))
        items.forEachIndexed { index, item ->
            val goal = snapshot.items[index].goal
            item.attempts.forEach { attempt ->
                require(attempt.startedActiveMs <= activeDurationMs)
                require(!attempt.startedAt.isBefore(timeSegments.first().startedAt) && !attempt.startedAt.isAfter(timeSegments.last().reportedAt))
                require(attempt.endedAt == null || !attempt.endedAt.isAfter(timeSegments.last().reportedAt))
                require(attempt.sets.size <= goal.setCount)
                attempt.sets.forEach { it.validate(goal) }
                val total = attempt.sets.fold(0L) { sum, set -> Math.addExact(sum, set.performance.amount) }
                require(if (goal is RoutineGoal.Hold) total <= activeDurationMs - attempt.startedActiveMs else total <= Int.MAX_VALUE)
            }
            val complete = item.attempts.lastOrNull()?.sets?.let { it.size == goal.setCount && it.all { set -> set.status == RoutineSetStatus.COMPLETED } } == true
            require(item.status != RoutineItemStatus.COMPLETED || complete)
            require(item.status != RoutineItemStatus.PARTIAL || !complete)
            require(item.status != RoutineItemStatus.IN_PROGRESS || item.openAttempt != null || !complete)
        }
    }
    companion object {
        private val processedStates = setOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.SKIPPED, RoutineItemStatus.PARTIAL)
        private val terminalStates = setOf(RoutineExecutionStatus.COMPLETED, RoutineExecutionStatus.PARTIALLY_COMPLETED, RoutineExecutionStatus.ABORTED)
        fun create(executionId: Long, revision: Long, authorityVersion: Long, status: RoutineExecutionStatus,
            snapshot: RoutineExecutionSnapshot, items: List<RoutineItemProgress>, timeSegments: List<RoutineTimeSegment>,
            endedAt: Instant? = null, reportedProgress: RoutineProgress? = null): RoutineExecution {
            val result = RoutineExecution(executionId, revision, authorityVersion, status, snapshot, frozen(items), frozen(timeSegments), endedAt)
            require(reportedProgress == null || reportedProgress == result.progress)
            return result
        }
    }
}
