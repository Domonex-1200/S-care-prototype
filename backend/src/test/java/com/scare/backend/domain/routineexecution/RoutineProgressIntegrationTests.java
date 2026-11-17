package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.routine.*;
import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.domain.routineexecution.dto.RoutineExecutionDtos.*;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.*;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.security.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class RoutineProgressIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired RoutineService routines;
    @Autowired RoutineExecutionService service;
    @Autowired ExerciseRecordService records;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean ExecutionCommandRepository commands;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JsonMapper mapper;
    JwtPrincipal principal;
    String token, key;
    RoutineResponse routine;
    Response execution;
    MockMvc mvc;
    static final Instant ANCHOR = Instant.parse("2026-01-01T00:00:00Z");
    @BeforeEach void setup() {
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var user=users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com","unused"));
        principal=new JwtPrincipal(user.getId(),user.getEmail(),user.getRole());
        token=tokens.createAccessToken(user.getId(),user.getEmail(),user.getRole());
        key=RoutineExecutionIntegrationTests.credential();
        routine=routines.create(principal,RoutineExecutionIntegrationTests.routineDraft());
        execution=service.start(principal,new StartRequest("progress",routine.routineId(),routine.revision(),Scope.ROUTINE,null),key);
        // Clock fixture only: commands and lifecycle transitions below all use real production services/HTTP.
        new TransactionTemplate(transactions).executeWithoutResult(tx -> em.createNativeQuery("update routine_executions set started_at=:time where id=:id")
                .setParameter("time",ANCHOR).setParameter("id",execution.executionId()).executeUpdate());
        refresh();
    }
    void refresh() { execution=service.detail(principal,execution.executionId()); }
    String item() { return execution.currentItemId(); }
    String attempt() { return execution.items().stream().filter(i->i.executionItemId().equals(item())).findFirst().orElseThrow().attempts().getLast().attemptId(); }
    TimeReport time(long ms) { return new TimeReport(execution.timeSegments().getLast().segmentId(),ANCHOR.plusMillis(ms),ms); }
    Command command(CommandType type,String item,String attempt,SetResult set,ExerciseRecordCreateRequest summary,TimeReport time) {
        return new Command(UUID.randomUUID().toString(),execution.revision(),type,item,attempt,set,summary,time);
    }
    Receipt apply(Command c) { var receipt=service.command(principal,execution.executionId(),c,key,1L); execution=receipt.execution();return receipt; }
    void start(long ms) { apply(command(CommandType.START_ITEM,item(),UUID.randomUUID().toString(),null,null,time(ms))); }
    void checkpoint(int number,int reps,long ms) { apply(command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(number,SetStatus.COMPLETED,reps,null),null,time(ms))); }
    ExerciseRecordCreateRequest summary(List<SetResult> sets,boolean completed,long ms) {
        var item=execution.snapshot().items().stream().filter(i->i.executionItemId().equals(item())).findFirst().orElseThrow();
        var attempt=execution.items().stream().filter(i->i.executionItemId().equals(item())).findFirst().orElseThrow().attempts().getLast();
        boolean plank=item.exerciseType()==ExerciseType.PLANK;
        long total=sets.stream().mapToLong(s->plank?s.holdDurationMs():s.repetitionCount()).sum();
        return new ExerciseRecordCreateRequest(item.exerciseType(),attempt.startedAt(),ANCHOR.plusMillis(ms),ms-attempt.startedActiveMs(),
                plank?null:Math.toIntExact(total),plank?total:null,null,List.of(),new ExerciseSessionDetails(1,
                new Goal(item.goal().setCount(),item.goal().repetitionsPerSet(),item.goal().holdDurationMsPerSet()),sets,
                completed?EndReason.GOAL_COMPLETED:EndReason.PARTIAL_RECORD_SAVED));
    }
    void skip(long ms) { apply(command(CommandType.SKIP_ITEM,item(),null,null,null,time(ms))); }
    void suspend(long ms) { apply(command(CommandType.SUSPEND,null,null,null,null,time(ms))); }
    void abort(long ms) { apply(command(CommandType.ABORT,null,null,null,null,time(ms))); }
    void error(String code,Command c) { assertEquals(code,assertThrows(ApiException.class,()->apply(c)).getCode()); }

    @Test void fullCompletionExplicitStartRestAndCheckpointSummaryNotDoubleCounted() {
        start(0); checkpoint(1,10,1000); checkpoint(2,10,2000);
        apply(command(CommandType.COMPLETE_ITEM,item(),attempt(),null,summary(List.of(new SetResult(1,SetStatus.COMPLETED,10,null),new SetResult(2,SetStatus.COMPLETED,10,null)),true,3000),time(3000)));
        assertEquals("RESTING",execution.phase()); assertEquals("START_ITEM",execution.nextAction());
        assertEquals(ItemStatus.WAITING,execution.items().get(1).status());
        error("EXECUTION_ATTEMPT_CONFLICT",command(CommandType.CHECKPOINT_SET,item(),UUID.randomUUID().toString(),new SetResult(1,SetStatus.COMPLETED,5,null),null,time(4000)));
        start(4000); checkpoint(1,5,5000);
        apply(command(CommandType.COMPLETE_ITEM,item(),attempt(),null,summary(List.of(new SetResult(1,SetStatus.COMPLETED,5,null)),true,5000),time(5000)));
        start(6000);
        var sets=List.of(new SetResult(1,SetStatus.COMPLETED,null,30000L),new SetResult(2,SetStatus.COMPLETED,null,30000L));
        apply(command(CommandType.COMPLETE_ITEM,item(),attempt(),null,summary(sets,true,66000),time(66000)));
        assertEquals("FINISH",execution.nextAction()); assertEquals(new Progress(3,3,3),execution.progress());
        apply(command(CommandType.FINISH,null,null,null,null,time(67000)));
        assertEquals("COMPLETED",execution.status()); assertNull(service.current(principal).execution());
        assertEquals(3,execution.records().size());
        assertEquals(20,records.detail(principal,execution.records().getFirst().recordId()).repetitionCount());
        routines.delete(principal,routine.routineId(),routine.revision());
        assertEquals(3,service.detail(principal,execution.executionId()).records().size());
    }

    @Test void skippedAndPartialPlankProducePartialCompletionAndOnlyStartedRecords() {
        skip(0); skip(1); start(2);
        var partial=new SetResult(1,SetStatus.PARTIAL,null,500L);
        apply(command(CommandType.CHECKPOINT_SET,item(),attempt(),partial,null,time(600)));
        apply(command(CommandType.PARTIAL_ITEM,item(),attempt(),null,summary(List.of(partial),false,1000),time(1000)));
        apply(command(CommandType.FINISH,null,null,null,null,time(1000)));
        assertEquals("PARTIALLY_COMPLETED",execution.status()); assertEquals(new Progress(3,0,3),execution.progress());
        assertEquals(1,execution.records().size());
        var record=records.detail(principal,execution.records().getFirst().recordId());
        assertNull(record.repetitionCount()); assertEquals(500L,record.holdDurationMs());
    }

    @Test void abortKeepsPartialRepetitionsAndUnstartedItemsWaiting() {
        start(0); checkpoint(1,10,1000);
        var partial=new SetResult(2,SetStatus.PARTIAL,3,null);
        apply(command(CommandType.CHECKPOINT_SET,item(),attempt(),partial,null,time(1500)));
        abort(2000);
        assertEquals("ABORTED",execution.status()); assertEquals(new Progress(1,0,3),execution.progress());
        assertEquals(ItemStatus.PARTIAL,execution.items().getFirst().status());
        assertEquals(ItemStatus.WAITING,execution.items().get(1).status());
        assertEquals(13,records.detail(principal,execution.records().getFirst().recordId()).repetitionCount());
    }

    @Test void lostResponseReplayIsDurableEvenAfterTerminalAndChangedPayloadConflicts() {
        start(0);
        var set=command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.COMPLETED,10,null),null,time(1000));
        var receipt=apply(set); abort(2000);
        assertEquals(receipt,service.command(principal,execution.executionId(),set,key,1L));
        var changed=new Command(set.commandId(),set.expectedRevision(),set.type(),set.executionItemId(),set.attemptId(),new SetResult(1,SetStatus.COMPLETED,11,null),null,set.time());
        error("EXECUTION_COMMAND_CONFLICT",changed);
        error("EXECUTION_TERMINAL",command(CommandType.TIME_CHECKPOINT,null,null,null,null,time(3000)));
        assertEquals(1,service.detail(principal,execution.executionId()).records().size());
    }

    @Test void outOfOrderDuplicateSetDifferentIdsAndConcurrentRequests() throws Exception {
        start(0);
        error("EXECUTION_SET_ORDER",command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(2,SetStatus.COMPLETED,10,null),null,time(1000)));
        var first=command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.COMPLETED,10,null),null,time(1000));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var a=pool.submit(()->{gate.await();return service.command(principal,execution.executionId(),first,key,1L);});
            var b=pool.submit(()->{gate.await();return service.command(principal,execution.executionId(),first,key,1L);});
            gate.countDown(); assertEquals(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        refresh(); checkpoint(1,10,1000); // Same set with another command id never adds performance twice.
        assertEquals(1,execution.items().getFirst().attempts().getFirst().sets().size());
        error("EXECUTION_SET_CONFLICT",command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.COMPLETED,11,null),null,time(1000)));
        error("EXECUTION_REVISION_CONFLICT",new Command("late",first.expectedRevision(),first.type(),first.executionItemId(),first.attemptId(),first.set(),null,first.time()));
    }

    @Test void differentConcurrentSetsOnSameRevisionHaveOneWinner() throws Exception {
        start(0);
        var a=command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.COMPLETED,10,null),null,time(1000));
        var b=command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.COMPLETED,11,null),null,time(1000));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var futures=new ArrayList<Future<String>>();
            for(var c:List.of(a,b)) futures.add(pool.submit(()->{gate.await();try{service.command(principal,execution.executionId(),c,key,1L);return "OK";}catch(ApiException e){return e.getCode();}}));
            gate.countDown(); var results=new ArrayList<String>();for(var f:futures) results.add(f.get(30,TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter("OK"::equals).count()); assertTrue(results.contains("EXECUTION_REVISION_CONFLICT"));
        } finally { pool.shutdownNow(); }
        refresh(); assertEquals(1,execution.items().getFirst().attempts().getFirst().sets().size());
    }

    @Test void suspensionResumeUsesNewAttemptNoGoalCarryAndExcludesGap() {
        start(0); checkpoint(1,10,1000); suspend(2000);
        assertEquals("SUSPENDED",execution.status()); assertEquals(1,execution.records().size()); assertEquals(new Progress(0,0,3),execution.progress());
        assertThrows(ApiException.class,()->routines.delete(principal,routine.routineId(),routine.revision()));
        assertThrows(ApiException.class,()->service.start(principal,new StartRequest("blocked",routine.routineId(),routine.revision(),Scope.ROUTINE,null),key));
        var oldAttempt=attempt();
        apply(command(CommandType.RESUME,null,null,null,null,new TimeReport("resume-1",ANCHOR.plusSeconds(86400),0L)));
        assertEquals("START_ITEM",execution.nextAction());
        apply(command(CommandType.START_ITEM,item(),UUID.randomUUID().toString(),null,null,new TimeReport("resume-1",ANCHOR.plusSeconds(86400),0L)));
        assertNotEquals(oldAttempt,attempt());
        assertTrue(execution.items().getFirst().attempts().getLast().sets().isEmpty());
        error("EXECUTION_ATTEMPT_CONFLICT",command(CommandType.CHECKPOINT_SET,item(),oldAttempt,new SetResult(2,SetStatus.COMPLETED,10,null),null,new TimeReport("resume-1",ANCHOR.plusSeconds(86401),1000L)));
        apply(command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.COMPLETED,10,null),null,new TimeReport("resume-1",ANCHOR.plusSeconds(86401),1000L)));
        apply(command(CommandType.ABORT,null,null,null,null,new TimeReport("resume-1",ANCHOR.plusSeconds(86402),2000L)));
        assertEquals(4000,execution.activeDurationMs()); assertEquals(2,execution.records().size());
        assertEquals(new Progress(1,0,3),execution.progress());
        assertEquals(20,execution.records().stream().mapToInt(l->records.detail(principal,l.recordId()).repetitionCount()).sum());
    }

    @Test void crashUsesLastConfirmedCheckpointAndZeroPerformanceStartedAttemptIsPreserved() {
        start(0); checkpoint(1,10,1000);
        apply(command(CommandType.SUSPEND,null,null,null,null,null));
        assertEquals(1000,execution.activeDurationMs());
        assertEquals(1000,records.detail(principal,execution.records().getFirst().recordId()).durationMs());
        apply(command(CommandType.ABORT,null,null,null,null,null));
        assertEquals(1000,execution.activeDurationMs());
        assertEquals(1,execution.records().size());
    }

    @Test void zeroPerformanceAbortBeforeStartCreatesNoRecordAndAfterStartCreatesZeroRecord() {
        abort(0); assertTrue(execution.records().isEmpty()); assertEquals(new Progress(0,0,3),execution.progress());
        execution=service.start(principal,new StartRequest("zero",routine.routineId(),routine.revision(),Scope.ROUTINE,null),key);
        var t=new TimeReport("initial",execution.startedAt(),0L);
        apply(command(CommandType.START_ITEM,item(),UUID.randomUUID().toString(),null,null,t));
        apply(command(CommandType.ABORT,null,null,null,null,t));
        assertEquals(0,records.detail(principal,execution.records().getFirst().recordId()).repetitionCount());
    }

    @Test void timeRegressionFutureOverflowWrongSegmentAndBadNullPerformanceAreRejected() {
        start(1000);
        for (var t:List.of(time(999),new TimeReport("bad",ANCHOR.plusSeconds(2),2000L),
                new TimeReport("initial",ANCHOR.plusMillis(1001),1002L),new TimeReport("initial",Instant.now().plusSeconds(300),Long.MAX_VALUE))) {
            error("VALIDATION_ERROR",command(CommandType.TIME_CHECKPOINT,null,null,null,null,t));
        }
        error("VALIDATION_ERROR",command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.PARTIAL,null,0L),null,time(1000)));
        error("EXECUTION_ITEMS_REMAIN",command(CommandType.FINISH,null,null,null,null,time(1000)));
    }

    @Test void summaryCannotLoseCheckpointChangeGoalOrInventCompletion() {
        start(0); checkpoint(1,10,1000);
        error("EXECUTION_SUMMARY_CONFLICT",command(CommandType.PARTIAL_ITEM,item(),attempt(),null,summary(List.of(),false,1000),time(1000)));
        error("EXECUTION_GOAL_CONFLICT",command(CommandType.COMPLETE_ITEM,item(),attempt(),null,summary(List.of(new SetResult(1,SetStatus.COMPLETED,10,null)),false,1000),time(1000)));
        error("EXECUTION_ITEM_STATE",command(CommandType.SKIP_ITEM,item(),null,null,null,time(1000)));
        error("EXECUTION_ITEM_ORDER",command(CommandType.START_ITEM,execution.items().get(1).executionItemId(),UUID.randomUUID().toString(),null,null,time(1000)));
    }

    @Test void recordClosureFailureRollsBackProgressTimeReceiptAndSlot() {
        start(0); checkpoint(1,10,1000);
        var c=command(CommandType.ABORT,null,null,null,null,time(2000));
        var before=execution;
        // Failure at the real record service boundary: a durable candidate closure forbids creation.
        records.discard(principal,"routine:"+execution.executionId()+":"+attempt());
        error("EXERCISE_RECORD_CANDIDATE_CLOSED",c);
        assertEquals(before,service.detail(principal,execution.executionId()));
        assertTrue(commands.findByExecution_IdAndCommandId(execution.executionId(),c.commandId()).isEmpty());
        assertNotNull(service.current(principal).execution()); assertTrue(execution.records().isEmpty());
    }

    @Test void receiptInsertionFailureRollsBackAlreadyInsertedRecordAndAllowsSameRequestRetry() {
        start(0); checkpoint(1,10,1000);
        var c=command(CommandType.ABORT,null,null,null,null,time(2000));
        var before=execution;
        long recordCount=records.list(principal,0,100).totalElements();
        org.mockito.Mockito.doThrow(new IllegalStateException("Simulated receipt storage failure"))
                .when(commands).saveAndFlush(org.mockito.ArgumentMatchers.any(ExecutionCommandEntity.class));
        assertThrows(IllegalStateException.class,()->apply(c));
        assertEquals(before,service.detail(principal,execution.executionId()));
        assertEquals(recordCount,records.list(principal,0,100).totalElements());
        assertNotNull(service.current(principal).execution());
        org.mockito.Mockito.reset(commands);
        var receipt=apply(c);
        assertEquals("ABORTED",receipt.execution().status());
        assertEquals(1,receipt.execution().records().size());
        assertEquals(receipt,service.command(principal,execution.executionId(),c,key,1L));
        assertEquals(recordCount+1,records.list(principal,0,100).totalElements());
    }

    @Test void oldAuthorityCannotReplayReceiptOrWriteAfterGenerationRotation() {
        start(0); checkpoint(1,10,1000);
        var c=command(CommandType.TIME_CHECKPOINT,null,null,null,null,time(2000));
        apply(c);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> em.createNativeQuery("update routine_executions set authority_version=authority_version+1,revision=revision+1 where id=:id")
                .setParameter("id",execution.executionId()).executeUpdate());
        error("EXECUTION_AUTHORITY_STALE",c);
        refresh(); error("EXECUTION_AUTHORITY_STALE",command(CommandType.ABORT,null,null,null,null,time(3000)));
        assertEquals(2000,service.detail(principal,execution.executionId()).activeDurationMs());
        // Generation rotation is a fixture, not an implemented device handoff endpoint.
    }

    @Test void partialSetCanIncreaseAndBecomeCompletedButCannotDecreaseOrLeakIntoNextSet() {
        start(0);
        apply(command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.PARTIAL,3,null),null,time(1000)));
        error("EXECUTION_SET_CONFLICT",command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.PARTIAL,2,null),null,time(1000)));
        error("EXECUTION_SET_ORDER",command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(2,SetStatus.COMPLETED,10,null),null,time(1000)));
        checkpoint(1,10,2000); checkpoint(2,10,3000); suspend(3000);
        assertEquals(ItemStatus.COMPLETED,execution.items().getFirst().status());
        assertEquals(new Progress(1,1,3),execution.progress());
        assertEquals(20,records.detail(principal,execution.records().getFirst().recordId()).repetitionCount());
    }

    @Test void plankHoldCannotExceedMeasuredAttemptDurationAndAllSkippedHasNoRecords() {
        skip(0); skip(0); start(0);
        error("VALIDATION_ERROR",command(CommandType.CHECKPOINT_SET,item(),attempt(),new SetResult(1,SetStatus.PARTIAL,null,500L),null,time(100)));
        abort(100);
        assertEquals(0L,records.detail(principal,execution.records().getFirst().recordId()).holdDurationMs());
        execution=service.start(principal,new StartRequest("skips",routine.routineId(),routine.revision(),Scope.ROUTINE,null),key);
        var t=new TimeReport("initial",execution.startedAt(),0L);
        for(int n=0;n<3;n++) apply(command(CommandType.SKIP_ITEM,item(),null,null,null,t));
        apply(command(CommandType.FINISH,null,null,null,null,t));
        assertEquals("PARTIALLY_COMPLETED",execution.status()); assertEquals(new Progress(3,0,3),execution.progress());
        assertTrue(execution.records().isEmpty());
    }

    @Test void httpAuthenticationOwnershipAuthorityAndMalformedCommand() throws Exception {
        var c=command(CommandType.TIME_CHECKPOINT,null,null,null,null,time(1000));
        String path="/api/v1/routine-executions/"+execution.executionId()+"/commands";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(c))).andExpect(status().isUnauthorized());
        var other=users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com","unused"));
        String otherToken=tokens.createAccessToken(other.getId(),other.getEmail(),other.getRole());
        mvc.perform(post(path).header("Authorization","Bearer "+otherToken).header("X-Execution-Key",key).header("X-Execution-Authority-Version",1)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(c))).andExpect(status().isNotFound());
        mvc.perform(post(path).header("Authorization","Bearer "+token).header("X-Execution-Key",key).header("X-Execution-Authority-Version",2)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(c))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXECUTION_AUTHORITY_STALE"));
        mvc.perform(post(path).header("Authorization","Bearer "+token).header("X-Execution-Key",key).header("X-Execution-Authority-Version",1)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(c))).andExpect(status().isOk()).andExpect(jsonPath("$.execution.activeDurationMs").value(1000));
        assertEquals(0,service.detail(principal,execution.executionId()).records().size());
    }
}
