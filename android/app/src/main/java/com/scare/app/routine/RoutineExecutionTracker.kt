package com.scare.app.routine

/** In-memory request/confirmed-state boundary, not a server simulator. All mutations are serialized.
 * Trusted future Repository callbacks supply confirmed projections; UI must not fabricate them.
 * Does not persist credentials, restore authority, send requests, or advance on a timer.
 */
class RoutineExecutionTracker {
    @Volatile var execution: RoutineExecution? = null
        private set
    @Volatile var pendingStart: RoutineStartRequest? = null
        private set
    @Volatile var pending: RoutinePendingCommand? = null
        private set
    @Volatile var authorityConfirmed: Boolean = false
        private set
    private var authorityCheck: RoutineAuthorityCheck? = null
    private val receipts = mutableMapOf<String, Long>()

    @Synchronized fun requestStart(request: RoutineStartRequest): Boolean {
        if (pendingStart == request) return false
        check(pendingStart == null && pending == null && execution == null)
        pendingStart = request
        return true
    }
    /** Start replay may already contain progressed state. It never grants recovered authority implicitly. */
    @Synchronized fun acceptStarted(startKey: String, confirmed: RoutineExecution): Boolean {
        val request = pendingStart ?: return false
        if (request.startKey != startKey) return false
        require(confirmed.snapshot.sourceRoutineId == request.routineId && confirmed.snapshot.sourceRoutineRevision == request.routineRevision && confirmed.snapshot.scope == request.scope)
        require(request.scope != RoutineExecutionScope.ITEM || confirmed.snapshot.items.single().sourceRoutineItemId == request.selectedRoutineItemId)
        require(!confirmed.isTerminal)
        execution = confirmed; pendingStart = null; authorityConfirmed = false
        return true
    }
    @Synchronized fun rejectStart(startKey: String, notAppliedConfirmed: Boolean): Boolean {
        if (pendingStart?.startKey != startKey) return false
        // Ambiguous failures retain the same key for reconciliation, never silently create another start.
        if (notAppliedConfirmed) pendingStart = null
        return true
    }
    /** Attach a server read after app entry; no claim that an exercise/camera or authority has resumed. */
    @Synchronized fun observe(confirmed: RoutineExecution) {
        check(execution == null && pendingStart == null && pending == null)
        execution = confirmed; authorityConfirmed = false
    }
    @Synchronized fun beginAuthorityCheck(): RoutineAuthorityCheck {
        val current = checkNotNull(execution); check(!current.isTerminal)
        authorityConfirmed = false
        return RoutineAuthorityCheck(current.executionId, current.revision, current.authorityVersion).also { authorityCheck = it }
    }
    @Synchronized fun confirmAuthority(check: RoutineAuthorityCheck, executionId: Long, revision: Long, authorityVersion: Long): Boolean {
        val current = execution ?: return false
        if (check !== authorityCheck || current.isTerminal || current.executionId != executionId || current.revision != revision || current.authorityVersion != authorityVersion) return false
        authorityCheck = null; authorityConfirmed = true
        return true
    }
    @Synchronized fun invalidateAuthority() { authorityCheck = null; authorityConfirmed = false }

    @Synchronized fun submit(commandId: String, action: RoutineAction): RoutineCommand {
        check(authorityConfirmed && pendingStart == null && pending == null)
        val current = checkNotNull(execution)
        require(commandId !in receipts)
        current.validate(action)
        return RoutineCommand(commandId, current.executionId, current.revision, current.authorityVersion, action).also {
            pending = RoutinePendingCommand(it, RoutineDeliveryStatus.IN_FLIGHT)
        }
    }
    @Synchronized fun outcomeUnknown(command: RoutineCommand): Boolean = delivery(command, RoutineDeliveryStatus.OUTCOME_UNKNOWN)
    @Synchronized fun rejected(command: RoutineCommand): Boolean = delivery(command, RoutineDeliveryStatus.REJECTED)
    private fun delivery(command: RoutineCommand, status: RoutineDeliveryStatus): Boolean {
        val current = pending ?: return false
        if (current.command != command || current.delivery == RoutineDeliveryStatus.REJECTED) return false
        pending = current.copy(delivery = status)
        return true
    }
    /** Explicit retry retains the exact command/revision/attempt identity. No automatic retransmission. */
    @Synchronized fun retryPending(): RoutineCommand {
        val current = checkNotNull(pending)
        check(authorityConfirmed && current.delivery != RoutineDeliveryStatus.IN_FLIGHT)
        pending = current.copy(delivery = RoutineDeliveryStatus.IN_FLIGHT)
        return current.command
    }
    @Synchronized fun dismissRejected() {
        check(pending?.delivery == RoutineDeliveryStatus.REJECTED)
        pending = null
    }
    @Synchronized fun acceptReceipt(commandId: String, acceptedRevision: Long, confirmed: RoutineExecution): Boolean {
        val previousRevision = receipts[commandId]
        if (previousRevision != null) {
            require(previousRevision == acceptedRevision)
            if (execution?.revision == acceptedRevision) require(execution == confirmed)
            return false
        }
        val waiting = pending ?: return false
        val current = checkNotNull(execution)
        val command = waiting.command
        if (command.commandId != commandId || confirmed.executionId != command.executionId) return false
        check(waiting.delivery != RoutineDeliveryStatus.REJECTED) { "Success contradicts confirmed rejection" }
        require(acceptedRevision == confirmed.revision && acceptedRevision > command.expectedRevision)
        require(confirmed.authorityVersion == command.authorityVersion && confirmed.snapshot == current.snapshot)
        require(confirmed.activeDurationMs >= current.activeDurationMs)
        require(confirmed.timeSegments.take(current.timeSegments.size - 1) == current.timeSegments.dropLast(1))
        if (command.action == RoutineAction.Resume) {
            require(confirmed.timeSegments.size == current.timeSegments.size + 1)
            require(confirmed.timeSegments.dropLast(1) == current.timeSegments && confirmed.timeSegments.last().elapsedMs == 0L)
        } else {
            require(confirmed.timeSegments.size == current.timeSegments.size)
            val beforeTime = current.timeSegments.last(); val afterTime = confirmed.timeSegments.last()
            require(beforeTime.segmentId == afterTime.segmentId && beforeTime.startedAt == afterTime.startedAt)
            require(afterTime.elapsedMs >= beforeTime.elapsedMs && !afterTime.reportedAt.isBefore(beforeTime.reportedAt))
        }
        validateReceipt(command.action, current, confirmed)
        execution = confirmed; pending = null; authorityCheck = null; receipts[commandId] = acceptedRevision
        if (confirmed.isTerminal) authorityConfirmed = false
        return true
    }
    @Synchronized fun sessionStart(): RoutineSessionStart? {
        val current = execution ?: return null
        if (!authorityConfirmed || pending != null || current.status != RoutineExecutionStatus.RUNNING) return null
        val item = current.currentItem ?: return null
        val attempt = item.openAttempt ?: return null
        return RoutineSessionStart(current.executionId, item.executionItemId, attempt.attemptId, checkNotNull(current.currentSnapshotItem).goal)
    }
    private fun validateReceipt(action: RoutineAction, before: RoutineExecution, after: RoutineExecution) {
        val expectedStatus = when (action) {
            is RoutineAction.Suspend -> RoutineExecutionStatus.SUSPENDED
            is RoutineAction.Abort -> RoutineExecutionStatus.ABORTED
            RoutineAction.Finish -> if (before.progress.achievedItems == before.progress.totalItems) RoutineExecutionStatus.COMPLETED else RoutineExecutionStatus.PARTIALLY_COMPLETED
            else -> RoutineExecutionStatus.RUNNING
        }
        require(after.status == expectedStatus)
        val currentId = before.currentItem?.executionItemId
        before.items.forEachIndexed { index, old ->
            if (old.executionItemId != currentId || action == RoutineAction.Resume || action == RoutineAction.Finish) require(after.items[index] == old)
        }
        val item = currentId?.let { id -> after.items.first { it.executionItemId == id } }
        val old = before.currentItem
        val oldAttempt = old?.openAttempt
        if (oldAttempt != null && action !is RoutineAction.StartItem && item != null) {
            val newest = item.attempts.last()
            require(newest.startedAt == oldAttempt.startedAt && newest.startedActiveMs == oldAttempt.startedActiveMs)
        }
        when (action) {
            is RoutineAction.StartItem -> {
                require(item?.status == RoutineItemStatus.IN_PROGRESS && item.openAttempt?.attemptId == action.attemptId)
                require(item.attempts.dropLast(1) == old?.attempts && item.openAttempt?.sets?.isEmpty() == true)
                require(item.openAttempt?.startedAt == after.timeSegments.last().reportedAt && item.openAttempt?.startedActiveMs == after.activeDurationMs)
            }
            is RoutineAction.CheckpointSet -> {
                require(item?.status == RoutineItemStatus.IN_PROGRESS && item.openAttempt?.attemptId == action.attemptId)
                val expected = checkNotNull(old?.openAttempt).sets.toMutableList()
                if (action.set.setNumber <= expected.size) expected[action.set.setNumber-1] = action.set else expected.add(action.set)
                require(item.openAttempt?.sets == expected && item.attempts.dropLast(1) == old.attempts.dropLast(1))
            }
            is RoutineAction.CompleteItem -> {
                validateSealed(item, old, action.report, RoutineItemStatus.COMPLETED)
                require(action.report.endedAt == after.timeSegments.last().reportedAt && action.report.durationMs == after.activeDurationMs - oldAttempt!!.startedActiveMs)
            }
            is RoutineAction.PartialItem -> {
                validateSealed(item, old, action.report, RoutineItemStatus.PARTIAL)
                require(action.report.endedAt == after.timeSegments.last().reportedAt && action.report.durationMs == after.activeDurationMs - oldAttempt!!.startedActiveMs)
            }
            is RoutineAction.SkipItem -> require(item?.status == RoutineItemStatus.SKIPPED)
            is RoutineAction.Suspend, is RoutineAction.Abort -> {
                if (oldAttempt != null) {
                    require(item != null && item.openAttempt == null)
                    require(item.attempts.dropLast(1) == old.attempts.dropLast(1) && item.attempts.last().attemptId == oldAttempt.attemptId)
                    val supplied = if (action is RoutineAction.Suspend) action.report else (action as RoutineAction.Abort).report
                    require(item.attempts.last().sets == (supplied?.sets ?: oldAttempt.sets))
                    require(item.attempts.last().endedAt == after.timeSegments.last().reportedAt)
                    if (supplied != null) require(supplied.endedAt == after.timeSegments.last().reportedAt && supplied.durationMs == after.activeDurationMs - oldAttempt.startedActiveMs)
                    val full = item.attempts.last().sets.size == before.currentSnapshotItem!!.goal.setCount &&
                        item.attempts.last().sets.all { it.status == RoutineSetStatus.COMPLETED }
                    val target = if (full) RoutineItemStatus.COMPLETED else if (action is RoutineAction.Suspend)
                        RoutineItemStatus.IN_PROGRESS else RoutineItemStatus.PARTIAL
                    require(item.status == target)
                } else if (action is RoutineAction.Abort && old?.status == RoutineItemStatus.IN_PROGRESS) {
                    require(item?.status == RoutineItemStatus.PARTIAL && item.attempts == old.attempts)
                } else require(item == old)
            }
            RoutineAction.Resume, RoutineAction.Finish -> Unit
        }
    }
    private fun validateSealed(item: RoutineItemProgress?, old: RoutineItemProgress?, report: RoutineSessionReport, status: RoutineItemStatus) {
        require(item?.status == status && item.openAttempt == null)
        val attempt = requireNotNull(item).attempts.last()
        require(attempt.attemptId == old?.openAttempt?.attemptId && attempt.sets == report.sets && attempt.endedAt == report.endedAt)
        require(item.attempts.dropLast(1) == requireNotNull(old).attempts.dropLast(1))
    }
}
