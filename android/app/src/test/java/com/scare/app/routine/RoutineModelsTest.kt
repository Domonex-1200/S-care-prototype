package com.scare.app.routine

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.session.*
import org.junit.Assert.*
import org.junit.Test

class RoutineModelsTest {
    private fun definition(items: List<RoutineItem>, name: String = "루틴") = RoutineDefinition.create(1, 0, name, items)
    private val item get() = RoutineItem(uuid(1), 1, rep(), 0)
    @Test fun definitionAcceptsDuplicateExerciseTypesWithDifferentIds() {
        val value = definition(listOf(item, item.copy(routineItemId = uuid(2), position = 2)))
        assertEquals(listOf(ExerciseType.SQUAT, ExerciseType.SQUAT), value.items.map { it.exerciseType })
    }
    @Test fun invalidNameAndEmptyOrOversizeDefinitionsAreRejected() {
        listOf("", " ", " 루틴", "루틴 ", "a".repeat(101), "a\nb").forEach { name -> assertThrows(IllegalArgumentException::class.java) { definition(listOf(item), name) } }
        assertThrows(IllegalArgumentException::class.java) { definition(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { definition((1..101).map { item.copy(routineItemId = uuid(it), position = it) }) }
    }
    @Test fun idsPositionsRevisionAndRestAreValidated() {
        assertThrows(IllegalArgumentException::class.java) { definition(listOf(item, item.copy(position = 2))) }
        assertThrows(IllegalArgumentException::class.java) { definition(listOf(item.copy(position = 2))) }
        assertThrows(IllegalArgumentException::class.java) { item.copy(restAfterMs = -1) }
        assertThrows(IllegalArgumentException::class.java) { item.copy(routineItemId = "local") }
        assertThrows(IllegalArgumentException::class.java) { RoutineDefinition.create(0, 0, "루틴", listOf(item)) }
        assertThrows(IllegalArgumentException::class.java) { RoutineDefinition.create(1, -1, "루틴", listOf(item)) }
    }
    @Test fun existingGoalTypesRetainValidationAndUnits() {
        assertEquals(ExerciseType.PLANK, hold().exerciseType)
        assertEquals(1000L, hold().targetPerSet)
        assertThrows(IllegalArgumentException::class.java) { RepetitionWorkoutGoal(ExerciseType.PLANK, 3, 1) }
        assertThrows(IllegalArgumentException::class.java) { RepetitionWorkoutGoal(ExerciseType.SQUAT, 0, 1) }
        assertThrows(IllegalArgumentException::class.java) { PlankWorkoutGoal(Long.MAX_VALUE, 2) }
    }
    @Test fun copiedTemplateProvenanceDoesNotChangePersonalIdentity() {
        val value = RoutineDefinition.create(2, 1, "복사본", listOf(item), RoutineTemplateOrigin(9, 3))
        assertEquals(2L, value.routineId); assertEquals(9L, value.sourceTemplate?.templateId)
    }
    @Test fun listsAndSnapshotsCannotBeMutatedByCallerOrCast() {
        val input = mutableListOf(item)
        val definition = definition(input)
        val snapshotItems = mutableListOf(RoutineSnapshotItem(uuid(2), item.routineItemId, 1, 1, item.goal, 0))
        val snap = RoutineExecutionSnapshot.create(1, 0, RoutineExecutionScope.ROUTINE, definition.name, snapshotItems)
        input.clear(); snapshotItems.clear()
        assertEquals(1, definition.items.size); assertEquals(1, snap.items.size)
        assertThrows(UnsupportedOperationException::class.java) { (snap.items as MutableList).clear() }
        assertThrows(UnsupportedOperationException::class.java) { (definition.items as MutableList).clear() }
        val updated = RoutineDefinition.create(1, 1, "변경", listOf(item.copy(goal = rep(sets = 2))))
        assertEquals(1, snap.items.single().goal.setCount); assertEquals(2, updated.items.single().goal.setCount)
    }
    @Test fun itemScopeRetainsSourcePositionButHasOwnExecutionOrder() {
        val snap = RoutineExecutionSnapshot.create(1, 2, RoutineExecutionScope.ITEM, "선택 운동",
            listOf(RoutineSnapshotItem(uuid(1), uuid(11), 7, 1, rep(), 0)))
        assertEquals(7, snap.items.single().sourcePosition); assertEquals(1, snap.items.single().position)
        assertThrows(IllegalArgumentException::class.java) { RoutineExecutionSnapshot.create(1, 2, RoutineExecutionScope.ITEM, "루틴", snapshot().items) }
    }
    @Test fun unknownSchemaAndInvalidSnapshotOrderAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { RoutineExecutionSnapshot.create(1, 2, RoutineExecutionScope.ROUTINE, "루틴", snapshot().items, 2) }
        assertThrows(IllegalArgumentException::class.java) { RoutineExecutionSnapshot.create(1, 2, RoutineExecutionScope.ROUTINE, "루틴", emptyList()) }
    }
    @Test fun waitingAndStartedItemsAreNotProcessedAndSetCompletionAloneDoesNotAchieveAnItem() {
        val s = snapshot()
        val e = execution(s, rows = listOf(row(s, 0, RoutineItemStatus.IN_PROGRESS, full(rep())), row(s, 1, RoutineItemStatus.WAITING)))
        assertEquals(RoutineProgress(0, 0, 2), e.progress)
        assertEquals(uuid(1), e.currentItem?.executionItemId); assertEquals(uuid(2), e.nextItem?.executionItemId)
    }
    @Test fun partialAndSkipCountOnlyTowardProgress() {
        val e = execution(statuses = listOf(RoutineItemStatus.PARTIAL, RoutineItemStatus.SKIPPED))
        assertEquals(1.0, e.progress.progressRatio, 0.0); assertEquals(0.0, e.progress.achievementRatio, 0.0)
        assertTrue(e.awaitingFinish); assertFalse(e.isTerminal)
    }
    @Test fun completedItemsCountIndependentlyAndEmptyTotalsAreRejected() {
        val e = execution(statuses = listOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.WAITING))
        assertEquals(0.5, e.progress.progressRatio, 0.0); assertEquals(0.5, e.progress.achievementRatio, 0.0)
        assertThrows(IllegalArgumentException::class.java) { RoutineProgress(0, 0, 0) }
        assertThrows(IllegalArgumentException::class.java) { RoutineProgress(1, 2, 2) }
    }
    @Test fun outOfOrderProcessedRowsAndFalseTerminalSuccessAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { execution(statuses = listOf(RoutineItemStatus.WAITING, RoutineItemStatus.COMPLETED)) }
        assertThrows(IllegalArgumentException::class.java) { execution(status = RoutineExecutionStatus.COMPLETED) }
        assertThrows(IllegalArgumentException::class.java) { execution(statuses = listOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.COMPLETED), status = RoutineExecutionStatus.PARTIALLY_COMPLETED) }
    }
    @Test fun resumedRestAndAwaitingFinishAreDerivedWithoutStartingAnything() {
        val e = execution(statuses = listOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.WAITING))
        assertTrue(e.isResting); assertEquals(10000L, e.restAfterPreviousMs); assertNull(e.currentItem?.openAttempt)
        val all = execution(statuses = listOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.COMPLETED))
        assertTrue(all.awaitingFinish); assertNull(all.currentItem); assertNull(all.nextItem)
    }
    @Test fun incomingServerOverflowIsPreservedAndFlaggedButLocalReportsCannotCreateIt() {
        val s = snapshot(listOf(rep()))
        val over = listOf(RoutineSetResult(1, RoutineSetStatus.COMPLETED, RoutinePerformance.Repetitions(4)))
        assertTrue(execution(s, rows = listOf(row(s, 0, RoutineItemStatus.COMPLETED, over))).hasOverTargetSets)
        assertThrows(IllegalArgumentException::class.java) { RoutineSessionReport.create(rep(), over, epoch, epoch.plusMillis(10000), 10000, true) }
    }
    @Test fun mismatchedPerformanceKindAndServerCounterMismatchAreRejected() {
        val s = snapshot(listOf(hold()))
        assertThrows(IllegalArgumentException::class.java) { execution(s, rows = listOf(row(s, 0, RoutineItemStatus.IN_PROGRESS, full(rep())))) }
        val e = execution()
        assertThrows(IllegalArgumentException::class.java) { RoutineExecution.create(e.executionId, e.revision, e.authorityVersion, e.status, e.snapshot, e.items, e.timeSegments, reportedProgress = RoutineProgress(1, 1, 2)) }
    }
    @Test fun abortedCanKeepWaitingItemsAndIsNotCompletion() {
        val e = execution(statuses = listOf(RoutineItemStatus.PARTIAL, RoutineItemStatus.WAITING), status = RoutineExecutionStatus.ABORTED)
        assertTrue(e.isTerminal); assertNull(e.currentItem); assertEquals(1, e.progress.processedItems)
    }
    @Test fun templateAndPersonalCopyRemainIndependentAndTemplatesAreImmutable() {
        val source = mutableListOf(item)
        val template = RoutineTemplate.create(9, 1, "기본", source)
        val personal = RoutineDefinition.create(10, 0, "복사", listOf(item.copy(routineItemId = uuid(2))), RoutineTemplateOrigin(9, 1))
        source.clear()
        assertEquals(uuid(1), template.items.single().routineItemId)
        assertEquals(uuid(2), personal.items.single().routineItemId)
        assertThrows(UnsupportedOperationException::class.java) { (template.items as MutableList).clear() }
    }
    @Test fun executionOwnsAttemptSetItemAndTimeListsWithoutMutableAliases() {
        val s = snapshot(listOf(rep()))
        val sets = full(rep()).toMutableList()
        val attempt = RoutineAttempt.create(uuid(101), epoch, 0, sets)
        val attempts = mutableListOf(attempt)
        val progress = RoutineItemProgress.create(uuid(1), RoutineItemStatus.IN_PROGRESS, attempts)
        val items = mutableListOf(progress)
        val time = mutableListOf(RoutineTimeSegment("initial", epoch, epoch.plusMillis(10000), 10000, false))
        val e = RoutineExecution.create(1, 0, 1, RoutineExecutionStatus.RUNNING, s, items, time)
        sets.clear(); attempts.clear(); items.clear(); time.clear()
        assertEquals(1, e.items.single().attempts.single().sets.size)
        listOf(e.items, e.timeSegments, e.items.single().attempts, e.items.single().attempts.single().sets).forEach { list ->
            assertThrows(UnsupportedOperationException::class.java) { (list as MutableList).clear() }
        }
    }
    @Test fun malformedTimeAndSealedGoalCompleteInProgressStateAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { RoutineTimeSegment("x", epoch, epoch.plusMillis(1), 2, false) }
        val s = snapshot(listOf(rep()))
        assertThrows(IllegalArgumentException::class.java) { execution(s, status = RoutineExecutionStatus.SUSPENDED,
            rows = listOf(row(s, 0, RoutineItemStatus.IN_PROGRESS, full(rep()), sealed = true))) }
    }
}
