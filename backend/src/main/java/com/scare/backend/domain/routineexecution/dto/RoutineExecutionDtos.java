package com.scare.backend.domain.routineexecution.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.routine.dto.RoutineWriteRequest;
import java.time.Instant;
import java.util.List;

/** Additive contract proposal. Never contains an execution secret or its stored hash. */
public final class RoutineExecutionDtos {
    private RoutineExecutionDtos() {}
    public enum Scope {
        ROUTINE, ITEM;
        @JsonCreator public static Scope fromWire(String value) { return value == null ? null : valueOf(value); }
    }
    public record StartRequest(String startKey, Long routineId, Long routineRevision, Scope scope,
                               String selectedRoutineItemId) {}
    public record Snapshot(int schemaVersion, String name, List<SnapshotItem> items) {
        public Snapshot { items = List.copyOf(items); }
    }
    public record SnapshotItem(String executionItemId, String sourceRoutineItemId, int sourcePosition, int position,
                               ExerciseType exerciseType, RoutineWriteRequest.Goal goal, long restAfterMs) {}
    public record Progress(int processedItems, int achievedItems, int totalItems) {}
    public record RecordLink(String executionItemId, Long recordId) {}
    public record Response(Long executionId, long revision, String status, Scope scope, Long sourceRoutineId,
                           long sourceRoutineRevision, Snapshot snapshot, String currentItemId,
                           Progress progress, String nextAction, long authorityVersion, Instant startedAt,
                           List<RecordLink> records, List<ItemProgress> items, List<TimeSegment> timeSegments,
                           long activeDurationMs, Instant endedAt, String phase) {}
    public enum CommandType { START_ITEM, CHECKPOINT_SET, COMPLETE_ITEM, PARTIAL_ITEM, SKIP_ITEM,
        TIME_CHECKPOINT, SUSPEND, RESUME, ABORT, FINISH }
    public enum ItemStatus { WAITING, IN_PROGRESS, COMPLETED, SKIPPED, PARTIAL }
    public record TimeReport(String segmentId, Instant reportedAt, Long elapsedMs) {}
    public record Command(String commandId, Long expectedRevision, CommandType type, String executionItemId,
                          String attemptId, com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.SetResult set,
                          com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest summary,
                          TimeReport time) {}
    public record Receipt(String commandId, long acceptedRevision, Response execution) {}
    public record Attempt(String attemptId, Instant startedAt, long startedActiveMs,
                          List<com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.SetResult> sets,
                          Long recordId, Instant endedAt) {
        public Attempt { sets = List.copyOf(sets); }
    }
    public record ItemProgress(String executionItemId, ItemStatus status, List<Attempt> attempts) {
        public ItemProgress { attempts = List.copyOf(attempts); }
    }
    public record TimeSegment(String segmentId, Instant startedAt, Instant reportedAt, long elapsedMs, boolean closed) {}
    public record ProgressState(List<ItemProgress> items, List<TimeSegment> segments) {
        public ProgressState { items = List.copyOf(items); segments = List.copyOf(segments); }
    }
    public record Current(Response execution) {}
    public record AuthorityCheck(Long executionId, long revision, long authorityVersion, String status) {}
}
