package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.routine.*;
import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.domain.routineexecution.dto.RoutineExecutionDtos.*;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.security.*;
import jakarta.persistence.*;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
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
class RoutineExecutionIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired RoutineService routines;
    @Autowired RoutineExecutionService service;
    @Autowired RoutineExecutionRepository executions;
    @Autowired ExecutionSlotRepository slots;
    @Autowired ExecutionRecordLinkRepository links;
    @Autowired ExerciseRecordService records;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JsonMapper mapper;
    MockMvc mvc;
    UserEntity user;
    JwtPrincipal principal;
    String token;
    String key;
    RoutineResponse routine;
    static final String PATH = "/api/v1/routine-executions";
    static String credential() {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    static RoutineWriteRequest routineDraft() {
        return new RoutineWriteRequest("실행 테스트 루틴", null, List.of(
                new RoutineWriteRequest.Item(null, ExerciseType.SQUAT, new RoutineWriteRequest.Goal(2,10,null),60000L),
                new RoutineWriteRequest.Item(null, ExerciseType.SQUAT, new RoutineWriteRequest.Goal(1,5,null),1000L),
                new RoutineWriteRequest.Item(null, ExerciseType.PLANK, new RoutineWriteRequest.Goal(2,null,30000L),0L)));
    }
    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com","unused"));
        principal = new JwtPrincipal(user.getId(),user.getEmail(),user.getRole());
        token = tokens.createAccessToken(user.getId(),user.getEmail(),user.getRole());
        key = credential();
        routine = routines.create(principal,routineDraft());
    }
    StartRequest request(String startKey) {
        return new StartRequest(startKey,routine.routineId(),routine.revision(),Scope.ROUTINE,null);
    }
    ResultActions start(StartRequest request, String executionKey) throws Exception {
        return mvc.perform(post(PATH).header("Authorization","Bearer "+token).header("X-Execution-Key",executionKey)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)));
    }
    ResultActions read(String path) throws Exception {
        return mvc.perform(get(path).header("Authorization","Bearer "+token));
    }
    Response result(ResultActions action) throws Exception {
        return mapper.readValue(action.andReturn().getResponse().getContentAsString(),Response.class);
    }
    ResultActions check(long id,String secret,long version) throws Exception {
        return mvc.perform(post(PATH+"/"+id+"/authority-check").header("Authorization","Bearer "+token)
                .header("X-Execution-Key",secret).header("X-Execution-Authority-Version",version));
    }
    /** Test-only lifecycle preparation: suspension/termination commands do not exist in this task. */
    void fixtureState(long id, String status, boolean release) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            em.find(UserEntity.class,user.getId(),LockModeType.PESSIMISTIC_WRITE);
            em.createNativeQuery("update routine_executions set status=:state,revision=revision+1 where id=:id")
                    .setParameter("state",status).setParameter("id",id).executeUpdate();
            if (release) slots.deleteById(user.getId());
        });
    }
    ExerciseRecordResponse record(JwtPrincipal owner,ExerciseType type) {
        return records.create(owner,UUID.randomUUID().toString(),new ExerciseRecordCreateRequest(type,
                Instant.parse("2026-11-10T00:00:00Z"),Instant.parse("2026-11-10T00:01:00Z"),60000L,
                type == ExerciseType.PLANK ? null : 10,type == ExerciseType.PLANK ? 1000L : null,null,List.of()));
    }

    @Test void startLostResponseRetryAndCurrentHistoryDetail() throws Exception {
        read(PATH+"/current").andExpect(status().isOk()).andExpect(jsonPath("$.execution").isEmpty());
        var body = request("lost");
        start(body,key).andExpect(status().isCreated()); // Response ignored to simulate response loss.
        var recovered = result(start(body,key).andExpect(status().isCreated()));
        assertEquals(recovered,service.detail(principal,recovered.executionId()));
        read(PATH).andExpect(jsonPath("$.totalElements").value(1));
        read(PATH+"/current").andExpect(jsonPath("$.execution.executionId").value(recovered.executionId()))
                .andExpect(jsonPath("$.execution.nextAction").value("START_ITEM"))
                .andExpect(jsonPath("$.execution.progress.totalItems").value(3))
                .andExpect(jsonPath("$.execution.progress.processedItems").value(0));
        assertEquals(3,recovered.snapshot().items().stream().map(SnapshotItem::executionItemId).distinct().count());
        assertEquals(1,recovered.authorityVersion());
        String json = mapper.writeValueAsString(recovered);
        assertFalse(json.contains(key)); assertFalse(json.contains("authorityKeyHash"));
        check(recovered.executionId(),key,1).andExpect(status().isOk());
        assertEquals(64,executions.findById(recovered.executionId()).orElseThrow().getAuthorityKeyHash().length());
    }

    @Test void sameKeyDifferentPayloadOrCredentialDoesNotCreateAnExecution() throws Exception {
        var r = result(start(request("same"),key));
        start(new StartRequest("same",routine.routineId(),routine.revision(),Scope.ITEM,
                routine.items().getFirst().routineItemId()),key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXECUTION_START_CONFLICT"));
        start(request("same"),credential()).andExpect(status().isForbidden());
        assertEquals(r,service.detail(principal,r.executionId()));
        assertEquals(1,service.history(principal,0,20).totalElements());
    }

    @Test void concurrentIdenticalStartsReturnOneExecutionAndDifferentStartsCompeteForOneSlot() throws Exception {
        var pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Response>> results = new ArrayList<>();
            var gate = new CountDownLatch(1);
            for (int i=0;i<4;i++) results.add(pool.submit(() -> {
                gate.await(); return result(start(request("one"),key).andExpect(status().isCreated()));
            }));
            gate.countDown();
            var ids = new HashSet<Long>();
            for(var result:results) ids.add(result.get(30,TimeUnit.SECONDS).executionId());
            assertEquals(1,ids.size());
            fixtureState(ids.iterator().next(),"ABORTED",true);
            var another = new CountDownLatch(1);
            List<Future<Integer>> statuses = new ArrayList<>();
            for (String id:List.of("different-a","different-b")) statuses.add(pool.submit(() -> {
                another.await(); return start(request(id),key).andReturn().getResponse().getStatus();
            }));
            another.countDown();
            var codes=new ArrayList<Integer>();
            for(var f:statuses) codes.add(f.get(30,TimeUnit.SECONDS));
            Collections.sort(codes); assertEquals(List.of(201,409),codes);
            assertTrue(slots.findById(user.getId()).isPresent());
            assertEquals(2,service.history(principal,0,20).totalElements());
        } finally { pool.shutdownNow(); }
    }

    @Test void suspendedFixtureRetainsSlotAndBlocksDeletionAndNewStart() throws Exception {
        var r = result(start(request("suspend"),key));
        fixtureState(r.executionId(),"SUSPENDED",false);
        start(request("second"),key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXECUTION_ALREADY_ACTIVE"));
        read(PATH+"/current").andExpect(jsonPath("$.execution.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.execution.nextAction").value("REVIEW_AND_RESUME"));
        mvc.perform(delete("/api/v1/routines/"+routine.routineId()+"?expectedRevision="+routine.revision())
                .header("Authorization","Bearer "+token)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTINE_HAS_ACTIVE_EXECUTION"));
    }

    @Test void liveEditCannotChangeSnapshotAndOriginalStartReplayRemainsValid() throws Exception {
        var body=request("snapshot");
        var r=result(start(body,key));
        routines.update(principal,routine.routineId(),new RoutineWriteRequest("새 원본",routine.revision(),
                List.of(new RoutineWriteRequest.Item(null,ExerciseType.LUNGE,new RoutineWriteRequest.Goal(1,1,null),0L))));
        assertEquals(r.snapshot(),service.detail(principal,r.executionId()).snapshot());
        assertEquals(r,result(start(body,key).andExpect(status().isCreated())));
        assertEquals("실행 테스트 루틴",r.snapshot().name());
        assertEquals(List.of(1,2,3),r.snapshot().items().stream().map(SnapshotItem::position).toList());
        assertEquals(60000L,r.snapshot().items().getFirst().restAfterMs());
        assertEquals(30000L,r.snapshot().items().getLast().goal().holdDurationMsPerSet());
    }

    @Test void singleItemExecutionHasIndependentIdsAndUsesSameAccountSlot() throws Exception {
        var selected=routine.items().get(1);
        var body=new StartRequest("item",routine.routineId(),routine.revision(),Scope.ITEM,selected.routineItemId());
        var r=result(start(body,key).andExpect(status().isCreated()));
        assertEquals(1,r.snapshot().items().size());
        var item=r.snapshot().items().getFirst();
        assertEquals(2,item.sourcePosition()); assertEquals(1,item.position());
        assertEquals(selected.routineItemId(),item.sourceRoutineItemId());
        assertNotEquals(selected.routineItemId(),item.executionItemId());
        assertEquals(5,item.goal().repetitionsPerSet());
        start(request("whole"),key).andExpect(status().isConflict());
    }

    @Test void ownershipAndAuthenticationApplyToEveryEndpointAndSourceRoutine() throws Exception {
        var r=result(start(request("private"),key));
        for(String path:List.of(PATH,PATH+"/current",PATH+"/"+r.executionId()))
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(PATH+"/"+r.executionId()+"/authority-check")).andExpect(status().isUnauthorized());
        var other=users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com","unused"));
        token=tokens.createAccessToken(other.getId(),other.getEmail(),other.getRole());
        read(PATH).andExpect(jsonPath("$.totalElements").value(0));
        read(PATH+"/current").andExpect(jsonPath("$.execution").isEmpty());
        read(PATH+"/"+r.executionId()).andExpect(status().isNotFound());
        check(r.executionId(),key,1).andExpect(status().isNotFound());
        start(request("private"),key).andExpect(status().isNotFound());
        assertEquals(r,service.detail(principal,r.executionId()));
    }

    @Test void validationStaleSourceAndWithdrawnUsersNeverConsumeSlot() throws Exception {
        for(var body:List.of(new StartRequest("",routine.routineId(),0L,Scope.ROUTINE,null),
                new StartRequest("x",routine.routineId(),0L,null,null),
                new StartRequest("x",routine.routineId(),0L,Scope.ITEM,null),
                new StartRequest("x",routine.routineId(),0L,Scope.ROUTINE,"unexpected"),
                new StartRequest("x",routine.routineId(),0L,Scope.ITEM,UUID.randomUUID().toString())))
            start(body,key).andExpect(status().isBadRequest());
        for(String invalid:List.of("", "device-id", "A".repeat(42),"A".repeat(44),"A".repeat(42)+"B"))
            start(request("invalid-key"),invalid).andExpect(status().isBadRequest());
        start(new StartRequest("stale",routine.routineId(),99L,Scope.ROUTINE,null),key).andExpect(status().isConflict());
        assertFalse(slots.existsById(user.getId()));
        assertEquals(0,service.history(principal,0,20).totalElements());
        for(String query:List.of("?size=0","?size=101","?page=-1","?size=no")) read(PATH+query).andExpect(status().isBadRequest());
        user.withdraw(); users.saveAndFlush(user);
        start(request("withdrawn"),key).andExpect(status().isForbidden());
        read(PATH+"/current").andExpect(status().isForbidden());
    }

    @Test void startDeleteRaceAlwaysHasOneConsistentWinner() throws Exception {
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var start=pool.submit(() -> { gate.await();return start(request("race"),key).andReturn().getResponse().getStatus(); });
            var deletion=pool.submit(() -> {
                gate.await();return mvc.perform(delete("/api/v1/routines/"+routine.routineId()+"?expectedRevision="+routine.revision())
                        .header("Authorization","Bearer "+token)).andReturn().getResponse().getStatus();
            });
            gate.countDown();int a=start.get(30,TimeUnit.SECONDS),b=deletion.get(30,TimeUnit.SECONDS);
            assertTrue((a==201&&b==409)||(a==404&&b==204),a+"/"+b);
            assertEquals(a==201,slots.existsById(user.getId()));
        } finally { pool.shutdownNow(); }
    }

    @Test void completedHistoryFixtureAndLinkedRecordSurviveRoutineDeletion() throws Exception {
        var r=result(start(request("history"),key));
        var saved=record(principal,ExerciseType.SQUAT);
        var linked=service.linkRecord(principal,r.executionId(),r.currentItemId(),saved.recordId(),key,1L,r.revision());
        assertEquals(1,linked.records().size());
        assertEquals(linked,service.linkRecord(principal,r.executionId(),r.currentItemId(),saved.recordId(),key,1L,r.revision()));
        fixtureState(r.executionId(),"ABORTED",true); // Terminal state/slot release fixture, not an abort API.
        routines.delete(principal,routine.routineId(),routine.revision());
        var historical=service.detail(principal,r.executionId());
        assertEquals(r.snapshot(),historical.snapshot());
        assertEquals(saved.recordId(),historical.records().getFirst().recordId());
        assertEquals(saved.recordId(),records.detail(principal,saved.recordId()).recordId());
        assertNull(service.current(principal).execution());
        assertEquals(historical,result(start(request("history"),key).andExpect(status().isCreated())));
    }

    @Test void authorityVersionFencesOldCredentialAfterPreparedRotation() throws Exception {
        var r=result(start(request("authority"),key));
        check(r.executionId(),credential(),1).andExpect(status().isForbidden());
        check(r.executionId(),key,2).andExpect(status().isConflict());
        String replacement=credential();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            em.find(UserEntity.class,user.getId(),LockModeType.PESSIMISTIC_WRITE);
            em.createNativeQuery("update routine_executions set authority_version=2,authority_key_hash=:hash,revision=revision+1 where id=:id")
                    .setParameter("hash",ExecutionAuthority.hash(replacement)).setParameter("id",r.executionId()).executeUpdate();
        }); // Simulates future handoff storage; no handoff API is claimed.
        check(r.executionId(),key,1).andExpect(status().isConflict());
        check(r.executionId(),replacement,2).andExpect(status().isOk());
        start(request("authority"),key).andExpect(status().isConflict());
        var saved=record(principal,ExerciseType.SQUAT);
        var failure=assertThrows(ApiException.class,()->service.linkRecord(principal,r.executionId(),r.currentItemId(),
                saved.recordId(),key,1L,r.revision()));
        assertEquals("EXECUTION_AUTHORITY_STALE",failure.getCode());
        assertFalse(links.existsById(saved.recordId()));
    }

    @Test void rollbackAfterFlushRemovesExecutionSlotAndRecordLinks() {
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {service.start(principal,request("rollback"),key);status.setRollbackOnly();});
        assertFalse(slots.existsById(user.getId()));
        assertTrue(executions.findByOwnerIdAndStartKey(user.getId(),"rollback").isEmpty());
        var r=service.start(principal,request("rollback"),key);
        var saved=record(principal,ExerciseType.SQUAT);
        tx.executeWithoutResult(status -> {
            service.linkRecord(principal,r.executionId(),r.currentItemId(),saved.recordId(),key,1L,r.revision());
            status.setRollbackOnly();
        });
        assertFalse(links.existsById(saved.recordId()));
        assertEquals(r,service.detail(principal,r.executionId()));
    }

    @Test void databaseRejectsDuplicateOwnerSlot() {
        var r=service.start(principal,request("constraint"),key);
        assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx ->
                em.createNativeQuery("insert into routine_execution_slots(owner_id,execution_id) values (:owner,:execution)")
                        .setParameter("owner",user.getId()).setParameter("execution",r.executionId()).executeUpdate()));
        assertEquals(r,service.current(principal).execution());
    }

    @Test void recordLinkRejectsOtherOwnerWrongItemTypeAndStaleRevision() {
        var r=service.start(principal,request("links"),key);
        var other=users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com","unused"));
        var otherRecord=record(new JwtPrincipal(other.getId(),other.getEmail(),other.getRole()),ExerciseType.SQUAT);
        assertThrows(ApiException.class,()->service.linkRecord(principal,r.executionId(),r.currentItemId(),
                otherRecord.recordId(),key,1L,r.revision()));
        var wrongType=record(principal,ExerciseType.PLANK);
        assertThrows(ApiException.class,()->service.linkRecord(principal,r.executionId(),r.currentItemId(),
                wrongType.recordId(),key,1L,r.revision()));
        var valid=record(principal,ExerciseType.SQUAT);
        assertThrows(ApiException.class,()->service.linkRecord(principal,r.executionId(),UUID.randomUUID().toString(),
                valid.recordId(),key,1L,r.revision()));
        assertThrows(ApiException.class,()->service.linkRecord(principal,r.executionId(),r.currentItemId(),
                valid.recordId(),key,1L,99L));
        assertTrue(service.detail(principal,r.executionId()).records().isEmpty());
    }
}
