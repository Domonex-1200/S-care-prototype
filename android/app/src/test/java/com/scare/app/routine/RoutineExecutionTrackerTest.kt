package com.scare.app.routine

import org.junit.Assert.*
import org.junit.Test

class RoutineExecutionTrackerTest {
    private fun acknowledge(t: RoutineExecutionTracker, id: String, next: RoutineExecution) {
        assertTrue(t.acceptReceipt(id, next.revision, next)); assertSame(next, t.execution); assertNull(t.pending)
    }
    @Test fun startKeepsServerIdsAbsentUntilMatchingResponseAndExplicitAuthorityCheck() {
        val t = RoutineExecutionTracker(); val request = RoutineStartRequest("start", 1, 2, RoutineExecutionScope.ROUTINE)
        assertTrue(t.requestStart(request)); assertFalse(t.requestStart(request)); assertNull(t.execution)
        assertFalse(t.acceptStarted("wrong", execution()))
        assertTrue(t.acceptStarted("start", execution())); assertFalse(t.authorityConfirmed); assertNull(t.sessionStart())
        assertThrows(IllegalStateException::class.java) { t.submit("c", RoutineAction.StartItem(uuid(1), uuid(101))) }
        assertFalse(t.confirmAuthority(t.beginAuthorityCheck(), 10, 0, 2)); assertTrue(t.confirmAuthority(t.beginAuthorityCheck(), 10, 0, 1))
    }
    @Test fun observedRestoredStateNeverRestoresAuthorityOrStartsCamera() {
        val t = RoutineExecutionTracker(); t.observe(execution())
        assertFalse(t.authorityConfirmed); assertNull(t.sessionStart())
        assertFalse(t.confirmAuthority(t.beginAuthorityCheck(), 11, 0, 1)); assertFalse(t.confirmAuthority(t.beginAuthorityCheck(), 10, 1, 1))
        assertThrows(IllegalStateException::class.java) { t.submit("c", RoutineAction.SkipItem(uuid(1))) }
    }
    @Test fun fullSequenceRequiresReceiptsManualNextStartAndExplicitFinish() {
        val s = snapshot()
        val initialTime = listOf(RoutineTimeSegment("initial", epoch, epoch, 0, false))
        val t = tracker(execution(s, segments = initialTime))
        t.submit("start1", RoutineAction.StartItem(uuid(1), uuid(101)))
        assertEquals(RoutineItemStatus.WAITING, t.execution?.currentItem?.status); assertNull(t.sessionStart())
        acknowledge(t, "start1", execution(s, revision = 1, rows = listOf(row(s, 0, RoutineItemStatus.IN_PROGRESS), row(s, 1, RoutineItemStatus.WAITING)), segments = initialTime))
        assertEquals(uuid(101), t.sessionStart()?.attemptId)
        t.submit("set1", RoutineAction.CheckpointSet(uuid(1), uuid(101), full(rep()).single()))
        acknowledge(t, "set1", execution(s, revision = 2, rows = listOf(row(s, 0, RoutineItemStatus.IN_PROGRESS, full(rep())), row(s, 1, RoutineItemStatus.WAITING))))
        assertEquals(0, t.execution?.progress?.processedItems)
        t.submit("done1", RoutineAction.CompleteItem(uuid(1), uuid(101), report(rep())))
        acknowledge(t, "done1", execution(s, revision = 3, statuses = listOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.WAITING)))
        assertTrue(t.execution!!.isResting); assertNull(t.sessionStart()); assertEquals(0.5, t.execution!!.progress.progressRatio, 0.0)
        t.submit("start2", RoutineAction.StartItem(uuid(2), uuid(102)))
        val attempt2 = RoutineAttempt.create(uuid(102), epoch.plusMillis(10000), 10000)
        val started2 = RoutineItemProgress.create(uuid(2), RoutineItemStatus.IN_PROGRESS, listOf(attempt2))
        acknowledge(t, "start2", execution(s, revision = 4, rows = listOf(row(s, 0, RoutineItemStatus.COMPLETED), started2)))
        val report2 = RoutineSessionReport.create(rep(), full(rep()), epoch.plusMillis(10000), epoch.plusMillis(20000), 10000, true)
        t.submit("done2", RoutineAction.CompleteItem(uuid(2), uuid(102), report2))
        val closed2 = RoutineItemProgress.create(uuid(2), RoutineItemStatus.COMPLETED,
            listOf(RoutineAttempt.create(uuid(102), epoch.plusMillis(10000), 10000, full(rep()), 101, epoch.plusMillis(20000))))
        val finalRows = listOf(row(s, 0, RoutineItemStatus.COMPLETED), closed2)
        val finalTime = listOf(RoutineTimeSegment("initial", epoch, epoch.plusMillis(20000), 20000, false))
        acknowledge(t, "done2", execution(s, revision = 5, rows = finalRows, segments = finalTime))
        assertTrue(t.execution!!.awaitingFinish); assertEquals(RoutineExecutionStatus.RUNNING, t.execution!!.status)
        t.submit("finish", RoutineAction.Finish)
        acknowledge(t, "finish", execution(s, revision = 6, rows = finalRows, status = RoutineExecutionStatus.COMPLETED,
            segments = listOf(finalTime.single().copy(closed = true))))
        assertFalse(t.authorityConfirmed); assertTrue(t.execution!!.isTerminal)
        assertThrows(IllegalStateException::class.java) { t.submit("late", RoutineAction.Finish) }
    }
    @Test fun unstartedSkipCreatesNoAttemptAndPartialCompletionIsNotGoalCompletion() {
        val s = snapshot(); val t = tracker(execution(s))
        t.submit("skip", RoutineAction.SkipItem(uuid(1)))
        acknowledge(t, "skip", execution(s, revision = 1, statuses = listOf(RoutineItemStatus.SKIPPED, RoutineItemStatus.WAITING)))
        assertTrue(t.execution!!.items.first().attempts.isEmpty())
        t.submit("skip2", RoutineAction.SkipItem(uuid(2)))
        acknowledge(t, "skip2", execution(s, revision = 2, statuses = listOf(RoutineItemStatus.SKIPPED, RoutineItemStatus.SKIPPED)))
        t.submit("finish", RoutineAction.Finish)
        acknowledge(t, "finish", execution(s, revision = 3, statuses = listOf(RoutineItemStatus.SKIPPED, RoutineItemStatus.SKIPPED), status = RoutineExecutionStatus.PARTIALLY_COMPLETED))
        assertEquals(RoutineProgress(2, 0, 2), t.execution!!.progress)
    }
    @Test fun partialItemMovesToRestWithoutCountingAchievement() {
        val s = snapshot(); val t = tracker(execution(s, statuses = listOf(RoutineItemStatus.IN_PROGRESS, RoutineItemStatus.WAITING)))
        t.submit("partial", RoutineAction.PartialItem(uuid(1), uuid(101), report(rep(), false)))
        acknowledge(t, "partial", execution(s, revision = 1, rows = listOf(row(s, 0, RoutineItemStatus.PARTIAL, listOf(partial(rep()))), row(s, 1, RoutineItemStatus.WAITING))))
        assertEquals(RoutineProgress(1, 0, 2), t.execution!!.progress); assertTrue(t.execution!!.isResting)
    }
    @Test fun partialItemIsIncludedInFinalPartiallyCompletedExecution() {
        val s = snapshot(); val t = tracker(execution(s, statuses = listOf(RoutineItemStatus.PARTIAL, RoutineItemStatus.COMPLETED)))
        t.submit("finish", RoutineAction.Finish)
        acknowledge(t, "finish", execution(s, revision = 1, statuses = listOf(RoutineItemStatus.PARTIAL, RoutineItemStatus.COMPLETED), status = RoutineExecutionStatus.PARTIALLY_COMPLETED))
        assertEquals(1.0, t.execution!!.progress.progressRatio, 0.0); assertEquals(0.5, t.execution!!.progress.achievementRatio, 0.0)
    }
    @Test fun suspendSealsAttemptAndResumeRequiresNewAttemptWithoutIncludingGap() {
        val s = snapshot(); val started = row(s, 0, RoutineItemStatus.IN_PROGRESS, listOf(partial(rep())))
        val t = tracker(execution(s, rows = listOf(started, row(s, 1, RoutineItemStatus.WAITING))))
        t.submit("suspend", RoutineAction.Suspend())
        val sealed = row(s, 0, RoutineItemStatus.IN_PROGRESS, started.attempts.single().sets, sealed = true)
        val suspended = execution(s, revision = 1, status = RoutineExecutionStatus.SUSPENDED, rows = listOf(sealed, row(s, 1, RoutineItemStatus.WAITING)))
        acknowledge(t, "suspend", suspended)
        assertEquals(0, t.execution!!.progress.processedItems)
        assertThrows(IllegalArgumentException::class.java) { t.submit("bad", RoutineAction.SkipItem(uuid(1))) }
        t.submit("resume", RoutineAction.Resume)
        val times = suspended.timeSegments + RoutineTimeSegment("resumed", epoch.plusMillis(60000), epoch.plusMillis(60000), 0, false)
        acknowledge(t, "resume", execution(s, revision = 2, rows = suspended.items, segments = times))
        assertEquals(10000L, t.execution!!.activeDurationMs); assertNull(t.sessionStart())
        t.submit("restart", RoutineAction.StartItem(uuid(1), uuid(999)))
        val attempt = RoutineAttempt.create(uuid(999), epoch.plusMillis(60000), 10000)
        val restarted = RoutineItemProgress.create(uuid(1), RoutineItemStatus.IN_PROGRESS, sealed.attempts + attempt)
        acknowledge(t, "restart", execution(s, revision = 3, rows = listOf(restarted, row(s, 1, RoutineItemStatus.WAITING)), segments = times))
        assertTrue(t.execution!!.currentItem!!.openAttempt!!.sets.isEmpty())
        assertEquals(1, t.execution!!.currentItem!!.attempts.first().sets.single().performance.amount.toInt())
    }
    @Test fun abortKeepsRecordedPartialAndWaitingItemsWithoutInventingRecords() {
        val s = snapshot(); val t = tracker(execution(s, statuses = listOf(RoutineItemStatus.IN_PROGRESS, RoutineItemStatus.WAITING)))
        t.submit("abort", RoutineAction.Abort(report(rep(), false)))
        acknowledge(t, "abort", execution(s, revision = 1, status = RoutineExecutionStatus.ABORTED,
            rows = listOf(row(s, 0, RoutineItemStatus.PARTIAL, listOf(partial(rep()))), row(s, 1, RoutineItemStatus.WAITING))))
        assertEquals(RoutineExecutionStatus.ABORTED, t.execution!!.status)
        assertTrue(t.execution!!.items.last().attempts.isEmpty())
    }
    @Test fun invalidOrderSkipAfterStartAndFinishBeforeProcessingAreRejected() {
        val t = tracker()
        assertThrows(IllegalArgumentException::class.java) { t.submit("skip2", RoutineAction.SkipItem(uuid(2))) }
        assertThrows(IllegalArgumentException::class.java) { t.submit("finish", RoutineAction.Finish) }
        assertThrows(IllegalArgumentException::class.java) { t.submit("resume", RoutineAction.Resume) }
        val running = tracker(execution(statuses = listOf(RoutineItemStatus.IN_PROGRESS, RoutineItemStatus.WAITING)))
        assertThrows(IllegalArgumentException::class.java) { running.submit("skip", RoutineAction.SkipItem(uuid(1))) }
        assertThrows(IllegalArgumentException::class.java) { running.submit("again", RoutineAction.StartItem(uuid(1), uuid(999))) }
        assertThrows(IllegalArgumentException::class.java) { running.submit("wrong", RoutineAction.CheckpointSet(uuid(1), uuid(102), full(rep()).single())) }
    }
    @Test fun unknownResultBlocksProgressAndRetryRetainsExactCommand() {
        val t = tracker(); val before = t.execution
        val command = t.submit("skip", RoutineAction.SkipItem(uuid(1)))
        assertThrows(IllegalStateException::class.java) { t.submit("duplicate", RoutineAction.SkipItem(uuid(1))) }
        assertTrue(t.outcomeUnknown(t.pending!!.command)); assertSame(before, t.execution)
        assertSame(command, t.retryPending()); assertSame(before, t.execution)
        acknowledge(t, "skip", execution(revision = 1, statuses = listOf(RoutineItemStatus.SKIPPED, RoutineItemStatus.WAITING)))
    }
    @Test fun confirmedRejectionDoesNotChangeProgressAndContradictingSuccessIsRejected() {
        val t = tracker(); val before = t.execution
        t.submit("skip", RoutineAction.SkipItem(uuid(1))); assertTrue(t.rejected(t.pending!!.command)); assertSame(before, t.execution)
        assertThrows(IllegalStateException::class.java) { t.acceptReceipt("skip", 1, execution(revision = 1, statuses = listOf(RoutineItemStatus.SKIPPED, RoutineItemStatus.WAITING))) }
        t.dismissRejected(); assertNull(t.pending); assertSame(before, t.execution)
    }
    @Test fun delayedWrongExecutionCommandAndAuthorityResponsesDoNotOverwriteState() {
        val t = tracker(); val before = t.execution; t.submit("skip", RoutineAction.SkipItem(uuid(1)))
        assertFalse(t.acceptReceipt("old", 1, execution(revision = 1)))
        assertFalse(t.acceptReceipt("skip", 1, execution(revision = 1, id = 11)))
        assertThrows(IllegalArgumentException::class.java) { t.acceptReceipt("skip", 1, execution(revision = 1, authority = 2)) }
        assertSame(before, t.execution); assertNotNull(t.pending)
    }
    @Test fun duplicateReceiptAppliesOnceAndCommandIdCannotBeReused() {
        val t = tracker(); t.submit("skip", RoutineAction.SkipItem(uuid(1)))
        val accepted = execution(revision = 1, statuses = listOf(RoutineItemStatus.SKIPPED, RoutineItemStatus.WAITING))
        acknowledge(t, "skip", accepted)
        assertFalse(t.acceptReceipt("skip", 1, accepted))
        assertThrows(IllegalArgumentException::class.java) { t.acceptReceipt("skip", 2, accepted) }
        assertThrows(IllegalArgumentException::class.java) { t.submit("skip", RoutineAction.SkipItem(uuid(2))) }
    }
    @Test fun completedCheckpointCannotFinishAnItemInTheReceipt() {
        val s = snapshot(); val t = tracker(execution(s, statuses = listOf(RoutineItemStatus.IN_PROGRESS, RoutineItemStatus.WAITING)))
        t.submit("set", RoutineAction.CheckpointSet(uuid(1), uuid(101), full(rep()).single()))
        assertThrows(IllegalArgumentException::class.java) { t.acceptReceipt("set", 1,
            execution(s, revision = 1, statuses = listOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.WAITING))) }
        assertEquals(0, t.execution!!.progress.processedItems)
    }
    @Test fun checkpointDuplicatesAreStableButDecreasesOverflowAndSkippedSetNumbersAreRejected() {
        val s = snapshot(listOf(rep(sets = 2)))
        val sets = listOf(RoutineSetResult(1, RoutineSetStatus.COMPLETED, RoutinePerformance.Repetitions(3)))
        val t = tracker(execution(s, rows = listOf(row(s, 0, RoutineItemStatus.IN_PROGRESS, sets))))
        assertThrows(IllegalArgumentException::class.java) { t.submit("decrease", RoutineAction.CheckpointSet(uuid(1), uuid(101), partial(rep()))) }
        assertThrows(IllegalArgumentException::class.java) { t.submit("overflow", RoutineAction.CheckpointSet(uuid(1), uuid(101), sets.single().copy(performance = RoutinePerformance.Repetitions(4)))) }
        assertThrows(IllegalArgumentException::class.java) { t.submit("order", RoutineAction.CheckpointSet(uuid(1), uuid(101), sets.single().copy(setNumber = 3))) }
        t.submit("same", RoutineAction.CheckpointSet(uuid(1), uuid(101), sets.single()))
        acknowledge(t, "same", execution(s, revision = 1, rows = t.execution!!.items))
        assertEquals(1, t.execution!!.currentItem!!.openAttempt!!.sets.size)
    }
    @Test fun invalidatedAuthorityBlocksRetryAndDoesNotReturnFromAnAcknowledgement() {
        val t = tracker(); t.submit("skip", RoutineAction.SkipItem(uuid(1))); t.outcomeUnknown(t.pending!!.command); t.invalidateAuthority()
        assertThrows(IllegalStateException::class.java) { t.retryPending() }
        acknowledge(t, "skip", execution(revision = 1, statuses = listOf(RoutineItemStatus.SKIPPED, RoutineItemStatus.WAITING)))
        assertFalse(t.authorityConfirmed); assertNull(t.sessionStart())
    }
    @Test fun uncertainStartRetainsOriginalKeyAndWrongSourceResponseIsRejected() {
        val t = RoutineExecutionTracker(); val request = RoutineStartRequest("start", 1, 2, RoutineExecutionScope.ITEM, uuid(11))
        t.requestStart(request); t.rejectStart("start", false); assertEquals(request, t.pendingStart)
        assertThrows(IllegalArgumentException::class.java) { t.acceptStarted("start", execution()) }
        t.rejectStart("start", true); assertNull(t.pendingStart)
        assertThrows(IllegalArgumentException::class.java) { RoutineStartRequest("x", 1, 2, RoutineExecutionScope.ITEM) }
    }
    @Test fun abortAfterSuspensionProcessesTheAlreadySealedPartialWithoutSavingItAgain() {
        val s = snapshot(); val partial = row(s, 0, RoutineItemStatus.IN_PROGRESS, listOf(partial(rep())), sealed = true)
        val old = execution(s, status = RoutineExecutionStatus.SUSPENDED, rows = listOf(partial, row(s, 1, RoutineItemStatus.WAITING)))
        val t = tracker(old)
        t.submit("abort", RoutineAction.Abort())
        val processed = RoutineItemProgress.create(uuid(1), RoutineItemStatus.PARTIAL, partial.attempts)
        acknowledge(t, "abort", execution(s, revision = 1, status = RoutineExecutionStatus.ABORTED,
            rows = listOf(processed, old.items[1])))
        assertEquals(partial.attempts, t.execution!!.items.first().attempts)
    }
    @Test fun oldAndInvalidatedAuthorityCheckRepliesCannotAuthorizeTheCurrentOwner() {
        val t = RoutineExecutionTracker(); t.observe(execution())
        val old = t.beginAuthorityCheck(); val newest = t.beginAuthorityCheck()
        assertFalse(t.confirmAuthority(old, 10, 0, 1))
        t.invalidateAuthority(); assertFalse(t.confirmAuthority(newest, 10, 0, 1))
        assertFalse(t.authorityConfirmed)
        val current = t.beginAuthorityCheck(); assertTrue(t.confirmAuthority(current, 10, 0, 1))
        assertFalse(t.confirmAuthority(current, 10, 0, 1))
    }
    @Test fun failureCallbacksNeedFullCommandProvenanceNotOnlyReusedCommandId() {
        val t = tracker(); val command = t.submit("skip", RoutineAction.SkipItem(uuid(1)))
        assertFalse(t.outcomeUnknown(command.copy(executionId = 99)))
        assertFalse(t.rejected(command.copy(authorityVersion = 2)))
        assertEquals(RoutineDeliveryStatus.IN_FLIGHT, t.pending!!.delivery)
        assertTrue(t.outcomeUnknown(command))
    }
}
