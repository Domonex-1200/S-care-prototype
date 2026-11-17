package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.routine.RoutineRepository;
import com.scare.backend.domain.routine.dto.RoutineResponse;
import com.scare.backend.domain.routineexecution.dto.RoutineExecutionDtos.*;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.*;
import com.scare.backend.global.security.JwtPrincipal;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.Duration;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly = true)
public class RoutineExecutionService {
    private final EntityManager em;
    private final RoutineRepository routines;
    private final RoutineExecutionRepository executions;
    private final ExecutionSlotRepository slots;
    private final ExerciseRecordRepository records;
    private final ExecutionRecordLinkRepository links;
    private final JsonMapper mapper;
    private final ExecutionCommandRepository commands;
    private final ExerciseRecordService recordService;
    private final jakarta.validation.Validator validator;
    public RoutineExecutionService(EntityManager em, RoutineRepository routines, RoutineExecutionRepository executions,
            ExecutionSlotRepository slots, ExerciseRecordRepository records, ExecutionRecordLinkRepository links, JsonMapper mapper,
            ExecutionCommandRepository commands, ExerciseRecordService recordService, jakarta.validation.Validator validator) {
        this.em = em; this.routines = routines; this.executions = executions; this.slots = slots;
        this.records = records; this.links = links; this.mapper = mapper;
        this.commands = commands; this.recordService = recordService; this.validator = validator;
    }
    @Transactional
    public Response start(JwtPrincipal principal, StartRequest request, String key) {
        var user = currentUser(principal, true);
        validateStart(request);
        String keyHash = ExecutionAuthority.hash(key);
        var previous = executions.findByOwnerIdAndStartKey(user.getId(), request.startKey());
        if (previous.isPresent()) {
            var existing = previous.get();
            if (!mapper.readValue(existing.getStartPayload(), StartRequest.class).equals(request))
                throw conflict("EXECUTION_START_CONFLICT", "Start key was used with a different request.");
            // A replay must never restore an old authority after future handoff/recovery.
            ExecutionAuthority.verify(existing, key, 1L);
            return response(existing);
        }
        if (slots.existsById(user.getId())) throw conflict("EXECUTION_ALREADY_ACTIVE", "An active/resumable execution already exists.");
        var routine = routines.findByIdAndOwnerIdAndDeletedAtIsNull(request.routineId(), user.getId()).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ROUTINE_NOT_FOUND", "Routine not found."));
        if (!routine.getRevision().equals(request.routineRevision()))
            throw conflict("ROUTINE_REVISION_CONFLICT", "Read the latest definition before starting.");
        var snapshotItems = new ArrayList<SnapshotItem>();
        for (var live : routine.getItems()) {
            RoutineResponse.Item item = live.response();
            if (request.scope() == Scope.ITEM && !item.routineItemId().equals(request.selectedRoutineItemId())) continue;
            snapshotItems.add(new SnapshotItem(UUID.randomUUID().toString(), item.routineItemId(), item.position(),
                    snapshotItems.size() + 1, item.exerciseType(), item.goal(), item.restAfterMs()));
        }
        if (snapshotItems.isEmpty()) invalid();
        var snapshot = new Snapshot(1, routine.getName(), snapshotItems);
        var execution = executions.saveAndFlush(new RoutineExecutionEntity(user, request.startKey(), mapper.writeValueAsString(request),
                mapper.writeValueAsString(snapshot), routine.getId(), routine.getRevision(), keyHash,
                snapshotItems.getFirst().executionItemId()));
        slots.saveAndFlush(new ExecutionSlotEntity(user, execution));
        return response(execution);
    }
    public Current current(JwtPrincipal principal) {
        var user = currentUser(principal, false);
        return new Current(slots.findById(user.getId()).map(slot -> response(slot.getExecution())).orElse(null));
    }
    public Response detail(JwtPrincipal principal, long id) { return response(owned(currentUser(principal, false).getId(), id)); }
    public com.scare.backend.domain.routine.dto.RoutinePage<Response> history(JwtPrincipal principal, int page, int size) {
        var user = currentUser(principal, false);
        if (page < 0 || size < 1 || size > 100) invalid();
        var result = executions.findByOwnerId(user.getId(), PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id")));
        return new com.scare.backend.domain.routine.dto.RoutinePage<>(result.stream().map(this::response).toList(),
                page, size, result.getTotalElements(), result.getTotalPages());
    }
    public AuthorityCheck checkAuthority(JwtPrincipal principal, long id, String key, Long version) {
        var execution = owned(currentUser(principal, false).getId(), id);
        ExecutionAuthority.verify(execution, key, version);
        return new AuthorityCheck(execution.getId(), execution.getRevision(), execution.getAuthorityVersion(), execution.getStatus().name());
    }
    /**
     * Internal integration for future item-finalization transactions, not a public record-link endpoint.
     * Does not finalize an item, count sets, or release the slot. The caller must include those atomically.
     */
    @Transactional
    public Response linkRecord(JwtPrincipal principal, long id, String itemId, long recordId,
                                String key, Long authorityVersion, Long expectedRevision) {
        var user = currentUser(principal, true);
        var execution = owned(user.getId(), id);
        ExecutionAuthority.verify(execution, key, authorityVersion);
        if (execution.getStatus() != RoutineExecutionEntity.Status.RUNNING)
            throw conflict("EXECUTION_NOT_RUNNING", "Execution must be running.");
        var snapshot = mapper.readValue(execution.getSnapshotPayload(), Snapshot.class);
        var item = snapshot.items().stream().filter(i -> i.executionItemId().equals(itemId)).findFirst().orElseThrow(() ->
                new ApiException(ErrorCode.VALIDATION_ERROR));
        var record = records.findByIdAndOwnerId(recordId, user.getId()).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "EXERCISE_RECORD_NOT_FOUND", "Exercise record not found."));
        if (mapper.readValue(record.getPayload(), ExerciseRecordCreateRequest.class).exerciseType() != item.exerciseType()) invalid();
        var existing = links.findById(recordId);
        if (existing.isPresent()) {
            if (existing.get().getExecutionId().equals(id) && existing.get().getExecutionItemId().equals(itemId)) return response(execution);
            throw conflict("EXECUTION_RECORD_CONFLICT", "Record is linked to a different execution item.");
        }
        if (expectedRevision == null || expectedRevision < 0) invalid();
        if (!execution.getRevision().equals(expectedRevision)) throw conflict("EXECUTION_REVISION_CONFLICT", "Execution revision differs.");
        links.saveAndFlush(new ExecutionRecordLinkEntity(record, execution, itemId));
        execution.recordLinked();
        em.flush();
        return response(execution);
    }
    private Response response(RoutineExecutionEntity execution) {
        var start = mapper.readValue(execution.getStartPayload(), StartRequest.class);
        var snapshot = mapper.readValue(execution.getSnapshotPayload(), Snapshot.class);
        var state = progressState(execution, snapshot);
        var current = state.items().stream().filter(i -> i.executionItemId().equals(execution.getCurrentItemId()) && (i.status() == ItemStatus.WAITING || i.status() == ItemStatus.IN_PROGRESS)).findFirst().orElse(null);
        boolean running = execution.getStatus() == RoutineExecutionEntity.Status.RUNNING;
        boolean open = current != null && !current.attempts().isEmpty() && current.attempts().getLast().endedAt() == null;
        String next = !running ? execution.getStatus() == RoutineExecutionEntity.Status.SUSPENDED ? "REVIEW_AND_RESUME" : "NONE"
                : current == null ? "FINISH" : open ? "CONTINUE_ITEM" : "START_ITEM";
        int processed = (int) state.items().stream().filter(i -> i.status() == ItemStatus.COMPLETED
                || i.status() == ItemStatus.PARTIAL || i.status() == ItemStatus.SKIPPED).count();
        int achieved = (int) state.items().stream().filter(i -> i.status() == ItemStatus.COMPLETED).count();
        String phase = !running ? execution.getStatus().name() : current == null ? "AWAITING_FINISH"
                : open ? "EXERCISING" : processed > 0 ? "RESTING" : "AWAITING_START";
        return new Response(execution.getId(), execution.getRevision(), execution.getStatus().name(), start.scope(),
                execution.getSourceRoutineId(), execution.getSourceRoutineRevision(), snapshot, current == null ? null : execution.getCurrentItemId(),
                new Progress(processed, achieved, snapshot.items().size()), next, execution.getAuthorityVersion(), execution.getStartedAt(),
                links.findByExecution_IdOrderByRecordIdAsc(execution.getId()).stream()
                        .map(link -> new RecordLink(link.getExecutionItemId(), link.getRecordId())).toList(),
                state.items(), state.segments(), activeMs(state.segments()), execution.getEndedAt(), phase);
    }
    /** Every mutation uses the same owner lock as start, source deletion and record creation. */
    @Transactional
    public Receipt command(JwtPrincipal principal, long id, Command command, String key, Long version) {
        var user = currentUser(principal, true);
        var execution = owned(user.getId(), id);
        ExecutionAuthority.verify(execution, key, version);
        if (command == null || command.commandId() == null || !command.commandId().matches("[A-Za-z0-9._:-]{1,128}")
                || command.expectedRevision() == null || command.expectedRevision() < 0 || command.type() == null) invalid();
        var replay = commands.findByExecution_IdAndCommandId(id, command.commandId());
        if (replay.isPresent()) {
            if (!mapper.readValue(replay.get().getRequestPayload(), Command.class).equals(command))
                throw conflict("EXECUTION_COMMAND_CONFLICT", "Command id has a different payload.");
            return mapper.readValue(replay.get().getResponsePayload(), Receipt.class);
        }
        if (!execution.getRevision().equals(command.expectedRevision()))
            throw conflict("EXECUTION_REVISION_CONFLICT", "Read current execution and reconcile pending commands.");
        boolean suspended = execution.getStatus() == RoutineExecutionEntity.Status.SUSPENDED;
        if (execution.getStatus() != RoutineExecutionEntity.Status.RUNNING && !suspended)
            throw conflict("EXECUTION_TERMINAL", "Execution is terminal.");
        if (suspended && command.type() != CommandType.RESUME && command.type() != CommandType.ABORT)
            throw conflict("EXECUTION_NOT_RUNNING", "Resume before progressing.");
        if (!suspended && command.type() == CommandType.RESUME)
            throw conflict("EXECUTION_STATE_CONFLICT", "Execution is already running.");
        validateCommandShape(command);
        var snapshot = mapper.readValue(execution.getSnapshotPayload(), Snapshot.class);
        var state = progressState(execution, snapshot);
        var items = new ArrayList<>(state.items());
        var segments = new ArrayList<>(state.segments());
        if (command.type() == CommandType.RESUME) {
            var time = command.time();
            if (time == null || time.segmentId() == null || !time.segmentId().matches("[A-Za-z0-9._:-]{1,128}")
                    || time.reportedAt() == null || time.elapsedMs() == null || time.elapsedMs() != 0
                    || time.reportedAt().isAfter(Instant.now())
                    || time.reportedAt().isBefore(segments.getLast().reportedAt())
                    || segments.stream().anyMatch(s -> s.segmentId().equals(time.segmentId()))) invalid();
            segments.add(new TimeSegment(time.segmentId(), time.reportedAt(), time.reportedAt(), 0, false));
        } else if (!suspended) {
            if (command.time() != null) reportTime(segments, command.time());
            else if (command.type() != CommandType.SUSPEND && command.type() != CommandType.ABORT) invalid();
        } else if (command.time() != null) invalid();
        long active = activeMs(segments);
        Instant boundary = segments.getLast().reportedAt();
        int index = -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).status() == ItemStatus.WAITING || items.get(i).status() == ItemStatus.IN_PROGRESS) { index = i; break; }
        }
        boolean itemCommand = switch (command.type()) {
            case START_ITEM, CHECKPOINT_SET, COMPLETE_ITEM, PARTIAL_ITEM, SKIP_ITEM -> true;
            default -> false;
        };
        if (itemCommand && (index < 0 || !items.get(index).executionItemId().equals(command.executionItemId())))
            throw conflict("EXECUTION_ITEM_ORDER", "Only the current item can be changed.");
        switch (command.type()) {
            case START_ITEM -> {
                var item = items.get(index);
                if (hasOpenAttempt(item)) throw conflict("EXECUTION_ATTEMPT_CONFLICT", "An attempt is already open.");
                if (command.attemptId() == null || !command.attemptId().matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
                        || items.stream().flatMap(i -> i.attempts().stream()).anyMatch(a -> a.attemptId().equals(command.attemptId()))) invalid();
                var attempts = new ArrayList<>(item.attempts());
                attempts.add(new Attempt(command.attemptId(), boundary, active, List.of(), null, null));
                items.set(index, new ItemProgress(item.executionItemId(), ItemStatus.IN_PROGRESS, attempts));
            }
            case CHECKPOINT_SET -> {
                var item = items.get(index);
                var attempt = requireAttempt(item, command.attemptId());
                var sets = mergeSet(attempt.sets(), command.set(), snapshot.items().get(index));
                validateSetTotals(sets, snapshot.items().get(index), active-attempt.startedActiveMs());
                replaceAttempt(items, index, new Attempt(attempt.attemptId(), attempt.startedAt(), attempt.startedActiveMs(), sets, null, null), ItemStatus.IN_PROGRESS);
            }
            case COMPLETE_ITEM, PARTIAL_ITEM -> {
                requireAttempt(items.get(index), command.attemptId());
                sealAttempt(principal, execution, snapshot.items().get(index), items, index, command.summary(), active, boundary,
                        command.type() == CommandType.COMPLETE_ITEM, false);
            }
            case SKIP_ITEM -> {
                if (items.get(index).status() != ItemStatus.WAITING || !items.get(index).attempts().isEmpty())
                    throw conflict("EXECUTION_ITEM_STATE", "Only an unstarted item may be skipped.");
                items.set(index, new ItemProgress(items.get(index).executionItemId(), ItemStatus.SKIPPED, List.of()));
            }
            case SUSPEND, ABORT -> {
                if (index >= 0 && hasOpenAttempt(items.get(index))) {
                    var attempt = items.get(index).attempts().getLast();
                    if (command.attemptId() != null && !command.attemptId().equals(attempt.attemptId())) invalid();
                    sealAttempt(principal, execution, snapshot.items().get(index), items, index, command.summary(), active, boundary,
                            false, true);
                } else {
                    if (command.summary() != null || command.attemptId() != null) invalid();
                }
                if (command.type() == CommandType.ABORT && index >= 0 && items.get(index).status() == ItemStatus.IN_PROGRESS)
                    items.set(index, new ItemProgress(items.get(index).executionItemId(), ItemStatus.PARTIAL, items.get(index).attempts()));
                if (!suspended) {
                    var last = segments.getLast();
                    segments.set(segments.size()-1, new TimeSegment(last.segmentId(), last.startedAt(), last.reportedAt(), last.elapsedMs(), true));
                }
            }
            case FINISH -> {
                if (index >= 0) throw conflict("EXECUTION_ITEMS_REMAIN", "All items must be processed before finishing.");
                var last = segments.getLast();
                segments.set(segments.size()-1, new TimeSegment(last.segmentId(), last.startedAt(), last.reportedAt(), last.elapsedMs(), true));
            }
            case RESUME, TIME_CHECKPOINT -> { }
        }
        var status = switch (command.type()) {
            case SUSPEND -> RoutineExecutionEntity.Status.SUSPENDED;
            case RESUME -> RoutineExecutionEntity.Status.RUNNING;
            case ABORT -> RoutineExecutionEntity.Status.ABORTED;
            case FINISH -> items.stream().allMatch(i -> i.status() == ItemStatus.COMPLETED)
                    ? RoutineExecutionEntity.Status.COMPLETED : RoutineExecutionEntity.Status.PARTIALLY_COMPLETED;
            default -> execution.getStatus();
        };
        boolean terminal = status == RoutineExecutionEntity.Status.ABORTED || status == RoutineExecutionEntity.Status.COMPLETED
                || status == RoutineExecutionEntity.Status.PARTIALLY_COMPLETED;
        String current = items.stream().filter(i -> i.status() == ItemStatus.WAITING || i.status() == ItemStatus.IN_PROGRESS)
                .map(ItemProgress::executionItemId).findFirst().orElse(execution.getCurrentItemId());
        execution.progress(mapper.writeValueAsString(new ProgressState(items, segments)), current, status, terminal ? boundary : null);
        if (terminal) slots.deleteById(user.getId());
        em.flush();
        var receipt = new Receipt(command.commandId(), execution.getRevision(), response(execution));
        commands.saveAndFlush(new ExecutionCommandEntity(execution, command.commandId(), mapper.writeValueAsString(command), mapper.writeValueAsString(receipt)));
        return receipt;
    }
    private static void validateCommandShape(Command c) {
        boolean item = switch (c.type()) { case START_ITEM, CHECKPOINT_SET, COMPLETE_ITEM, PARTIAL_ITEM, SKIP_ITEM -> true; default -> false; };
        if (!item && c.executionItemId() != null) invalid();
        if (c.type() != CommandType.CHECKPOINT_SET && c.set() != null) invalid();
        if (c.type() != CommandType.COMPLETE_ITEM && c.type() != CommandType.PARTIAL_ITEM
                && c.type() != CommandType.SUSPEND && c.type() != CommandType.ABORT && c.summary() != null) invalid();
        if (c.type() != CommandType.START_ITEM && c.type() != CommandType.CHECKPOINT_SET && c.type() != CommandType.COMPLETE_ITEM
                && c.type() != CommandType.PARTIAL_ITEM && c.type() != CommandType.SUSPEND && c.type() != CommandType.ABORT && c.attemptId() != null) invalid();
        if ((c.type() == CommandType.COMPLETE_ITEM || c.type() == CommandType.PARTIAL_ITEM) && c.summary() == null) invalid();
    }
    private static void reportTime(List<TimeSegment> segments, TimeReport time) {
        var last = segments.getLast();
        if (last.closed() || !last.segmentId().equals(time.segmentId()) || time.reportedAt() == null || time.elapsedMs() == null
                || time.elapsedMs() < last.elapsedMs() || time.reportedAt().isBefore(last.reportedAt())
                || time.reportedAt().isAfter(Instant.now())
                || time.elapsedMs() - last.elapsedMs() > Duration.between(last.reportedAt(), time.reportedAt()).toMillis()
                || time.elapsedMs() > Duration.between(last.startedAt(), time.reportedAt()).toMillis()) invalid();
        segments.set(segments.size()-1, new TimeSegment(last.segmentId(), last.startedAt(), time.reportedAt(), time.elapsedMs(), false));
    }
    private static boolean hasOpenAttempt(ItemProgress item) { return !item.attempts().isEmpty() && item.attempts().getLast().endedAt() == null; }
    private static Attempt requireAttempt(ItemProgress item, String id) {
        if (!hasOpenAttempt(item) || !item.attempts().getLast().attemptId().equals(id))
            throw conflict("EXECUTION_ATTEMPT_CONFLICT", "Start a new attempt explicitly; old attempts cannot be resumed.");
        return item.attempts().getLast();
    }
    private static void replaceAttempt(List<ItemProgress> items, int index, Attempt attempt, ItemStatus status) {
        var item = items.get(index);
        var attempts = new ArrayList<>(item.attempts());
        attempts.set(attempts.size()-1, attempt);
        items.set(index, new ItemProgress(item.executionItemId(), status, attempts));
    }
    private static List<SetResult> mergeSet(
            List<SetResult> stored,
            SetResult set, SnapshotItem item) {
        if (set == null || set.setNumber() == null || set.setNumber() < 1 || set.setNumber() > item.goal().setCount() || set.status() == null) invalid();
        boolean plank = item.exerciseType() == ExerciseType.PLANK;
        Long value = plank ? set.holdDurationMs() : set.repetitionCount() == null ? null : set.repetitionCount().longValue();
        long target = plank ? item.goal().holdDurationMsPerSet() : item.goal().repetitionsPerSet();
        if ((plank ? set.repetitionCount() != null : set.holdDurationMs() != null) || value == null || value < 0
                || (set.status() == SetStatus.COMPLETED ? value < target : value >= target)) invalid();
        var result = new ArrayList<>(stored);
        int number = set.setNumber();
        if (number <= stored.size()) {
            var previous = stored.get(number-1);
            if (previous.equals(set)) return result;
            long before = plank ? previous.holdDurationMs() : previous.repetitionCount();
            if (number != stored.size() || previous.status() != SetStatus.PARTIAL || value < before)
                throw conflict("EXECUTION_SET_CONFLICT", "A confirmed set cannot be changed or decreased.");
            result.set(number-1, set);
        } else {
            if (number != stored.size()+1 || !stored.isEmpty() && stored.getLast().status() == SetStatus.PARTIAL)
                throw conflict("EXECUTION_SET_ORDER", "Sets must be submitted in order.");
            result.add(set);
        }
        return result;
    }
    private static void validateSetTotals(List<SetResult> sets, SnapshotItem item, long durationMs) {
        long total = 0;
        try {
            for (var set : sets) total = Math.addExact(total, item.exerciseType() == ExerciseType.PLANK ? set.holdDurationMs() : set.repetitionCount());
        } catch (ArithmeticException e) { invalid(); }
        if (item.exerciseType() == ExerciseType.PLANK ? total > durationMs : total > Integer.MAX_VALUE) invalid();
    }
    private void sealAttempt(JwtPrincipal principal, RoutineExecutionEntity execution, SnapshotItem snapshot,
            List<ItemProgress> items, int index, ExerciseRecordCreateRequest summary, long active, Instant boundary,
            boolean requireComplete, boolean suspending) {
        var attempt = items.get(index).attempts().getLast();
        var goal = snapshot.goal();
        var expectedGoal = new Goal(goal.setCount(), goal.repetitionsPerSet(), goal.holdDurationMsPerSet());
        if (summary == null) {
            boolean completed = attempt.sets().size() == goal.setCount() && attempt.sets().stream().allMatch(s -> s.status() == SetStatus.COMPLETED);
            long total = 0;
            for (var set : attempt.sets()) total = Math.addExact(total, snapshot.exerciseType() == ExerciseType.PLANK ? set.holdDurationMs() : set.repetitionCount());
            summary = new ExerciseRecordCreateRequest(snapshot.exerciseType(), attempt.startedAt(), boundary, active-attempt.startedActiveMs(),
                    snapshot.exerciseType() == ExerciseType.PLANK ? null : Math.toIntExact(total), snapshot.exerciseType() == ExerciseType.PLANK ? total : null,
                    null, List.of(), new ExerciseSessionDetails(1, expectedGoal, attempt.sets(),
                    completed ? EndReason.GOAL_COMPLETED : EndReason.PARTIAL_RECORD_SAVED));
        }
        if (!validator.validate(summary).isEmpty() || summary.exerciseType() != snapshot.exerciseType()
                || !summary.startedAt().equals(attempt.startedAt()) || !summary.endedAt().equals(boundary)
                || summary.durationMs() != active-attempt.startedActiveMs() || summary.sessionDetails() == null
                || !expectedGoal.equals(summary.sessionDetails().goal()) || summary.sessionDetails().sets() == null
                || summary.sessionDetails().endReason() == null) invalid();
        var finalSets = summary.sessionDetails().sets();
        var merged = attempt.sets();
        for (var set : finalSets) merged = mergeSet(merged, set, snapshot);
        if (!merged.equals(finalSets)) throw conflict("EXECUTION_SUMMARY_CONFLICT", "Final summary must preserve every confirmed set.");
        validateSetTotals(finalSets, snapshot, active-attempt.startedActiveMs());
        boolean complete = summary.sessionDetails().endReason() == EndReason.GOAL_COMPLETED;
        if (requireComplete != complete && !suspending)
            throw conflict("EXECUTION_GOAL_CONFLICT", "Command and goal attainment differ.");
        String candidate = "routine:"+execution.getId()+":"+attempt.attemptId();
        var saved = recordService.create(principal, candidate, summary);
        var record = records.findById(saved.recordId()).orElseThrow();
        links.saveAndFlush(new ExecutionRecordLinkEntity(record, execution, snapshot.executionItemId()));
        execution.recordLinked();
        replaceAttempt(items, index, new Attempt(attempt.attemptId(), attempt.startedAt(), attempt.startedActiveMs(), finalSets,
                saved.recordId(), boundary), complete ? ItemStatus.COMPLETED : suspending ? ItemStatus.IN_PROGRESS : ItemStatus.PARTIAL);
    }

    private ProgressState progressState(RoutineExecutionEntity execution, Snapshot snapshot) {
        if (execution.getProgressPayload() != null) return mapper.readValue(execution.getProgressPayload(), ProgressState.class);
        return new ProgressState(snapshot.items().stream().map(i -> new ItemProgress(i.executionItemId(), ItemStatus.WAITING, List.of())).toList(),
                List.of(new TimeSegment("initial", execution.getStartedAt(), execution.getStartedAt(), 0, false)));
    }
    private static long activeMs(List<TimeSegment> segments) {
        long total = 0;
        try { for (var segment : segments) total = Math.addExact(total, segment.elapsedMs()); }
        catch (ArithmeticException e) { invalid(); }
        return total;
    }

    private RoutineExecutionEntity owned(Long ownerId, long id) {
        return executions.findByIdAndOwnerId(id, ownerId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "EXECUTION_NOT_FOUND", "Execution not found."));
    }
    private UserEntity currentUser(JwtPrincipal principal, boolean lock) {
        if (principal == null || principal.userId() == null) throw new ApiException(ErrorCode.AUTH_REQUIRED);
        var user = lock ? em.find(UserEntity.class, principal.userId(), LockModeType.PESSIMISTIC_WRITE)
                : em.find(UserEntity.class, principal.userId());
        if (user == null) throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        if (user.getStatus() == UserStatus.WITHDRAWN) throw new ApiException(ErrorCode.USER_WITHDRAWN);
        return user;
    }
    private static void validateStart(StartRequest request) {
        if (request == null || request.startKey() == null || !request.startKey().matches("[A-Za-z0-9._:-]{1,128}")
                || request.routineId() == null || request.routineId() < 1 || request.routineRevision() == null
                || request.routineRevision() < 0 || request.scope() == null) invalid();
        if (request.scope() == Scope.ROUTINE && request.selectedRoutineItemId() != null) invalid();
        if (request.scope() == Scope.ITEM && (request.selectedRoutineItemId() == null
                || !request.selectedRoutineItemId().matches("[a-f0-9-]{36}"))) invalid();
    }
    private static ApiException conflict(String code, String message) { return new ApiException(HttpStatus.CONFLICT, code, message); }
    private static void invalid() { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
}
