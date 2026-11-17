package com.scare.backend.domain.routine;

import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.security.*;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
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
@Import(RoutineManagementIntegrationTests.GuardTestConfiguration.class)
class RoutineManagementIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired RoutineService service;
    @Autowired RoutineRepository routines;
    @Autowired RoutineTemplateRepository templates;
    @Autowired ExerciseRecordService records;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManager em;
    @Autowired JsonMapper mapper;
    @Autowired TestExecutionGuard guard;
    MockMvc mvc;
    UserEntity user;
    JwtPrincipal principal;
    String token;
    static final String PATH = "/api/v1/routines";
    static final String TEMPLATES = "/api/v1/routine-templates";

    /** Boundary test double, not production execution storage or R18 implementation. */
    static class TestExecutionGuard implements RoutineDeletionGuard {
        final Set<Long> blocked = ConcurrentHashMap.newKeySet();
        @Override public void checkDeletable(Long ownerId, Long routineId) {
            if (blocked.contains(routineId)) throw new ApiException(HttpStatus.CONFLICT,
                    "ROUTINE_HAS_ACTIVE_EXECUTION", "Active/resumable execution prevents deletion.");
        }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class GuardTestConfiguration {
        @Bean TestExecutionGuard executionGuard() { return new TestExecutionGuard(); }
    }
    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        principal = new JwtPrincipal(user.getId(), user.getEmail(), user.getRole());
        token = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
    }
    static RoutineWriteRequest.Item repetition(String id, ExerciseType type, int sets, int reps) {
        return new RoutineWriteRequest.Item(id, type, new RoutineWriteRequest.Goal(sets, reps, null), 60000L);
    }
    static RoutineWriteRequest.Item plank() {
        return new RoutineWriteRequest.Item(null, ExerciseType.PLANK, new RoutineWriteRequest.Goal(2, null, 30000L), 0L);
    }
    static RoutineWriteRequest draft() {
        return new RoutineWriteRequest("내 루틴", null, List.of(repetition(null, ExerciseType.SQUAT, 3, 10),
                repetition(null, ExerciseType.SQUAT, 2, 8), plank()));
    }
    ResultActions write(HttpMethod method, String path, Object body) throws Exception {
        return mvc.perform(request(method, path).header("Authorization", "Bearer "+token)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body)));
    }
    ResultActions read(String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer "+token));
    }
    RoutineResponse result(ResultActions action) throws Exception {
        return mapper.readValue(action.andReturn().getResponse().getContentAsString(), RoutineResponse.class);
    }
    RoutineResponse create() throws Exception {
        return result(write(HttpMethod.POST, PATH, draft()).andExpect(status().isCreated()));
    }
    RoutineWriteRequest retained(RoutineResponse r, String name) {
        return new RoutineWriteRequest(name, r.revision(), r.items().stream().map(i ->
                new RoutineWriteRequest.Item(i.routineItemId(), i.exerciseType(), i.goal(), i.restAfterMs())).toList());
    }
    ResultActions deleteRoutine(long id, long revision) throws Exception {
        return mvc.perform(delete(PATH+"/"+id+"?expectedRevision="+revision).header("Authorization", "Bearer "+token));
    }

    @Test void createListDetailAndRepeatedExerciseItemsHaveSeparateIds() throws Exception {
        var r = create();
        assertEquals(0, r.revision());
        assertEquals(3, r.items().stream().map(RoutineResponse.Item::routineItemId).distinct().count());
        assertEquals(List.of(1,2,3), r.items().stream().map(RoutineResponse.Item::position).toList());
        assertEquals(r.items().get(0).exerciseType(), r.items().get(1).exerciseType());
        read(PATH+"/"+r.routineId()).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("내 루틴"));
        read(PATH).andExpect(jsonPath("$.totalElements").value(1));
        read(PATH+"?page=5&size=1").andExpect(jsonPath("$.content.length()").value(0));
        for (var type : List.of(ExerciseType.LUNGE, ExerciseType.PUSH_UP)) {
            write(HttpMethod.POST, PATH, new RoutineWriteRequest("다른 운동", null,
                    List.of(repetition(null, type, 1, 1)))).andExpect(status().isCreated());
        }
    }

    @Test void anonymousAndOtherUsersCannotCrudPrivateRoutines() throws Exception {
        var r = create();
        for (var endpoint : List.of(PATH, PATH+"/"+r.routineId(), TEMPLATES, TEMPLATES+"/1"))
            mvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
        for (var endpoint : List.of(PATH, TEMPLATES+"/1/copies"))
            mvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
        mvc.perform(put(PATH+"/"+r.routineId()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(PATH+"/"+r.routineId()+"?expectedRevision=0")).andExpect(status().isUnauthorized());
        var other = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        token = tokens.createAccessToken(other.getId(), other.getEmail(), other.getRole());
        read(PATH).andExpect(jsonPath("$.totalElements").value(0));
        read(PATH+"/"+r.routineId()).andExpect(status().isNotFound());
        write(HttpMethod.PUT, PATH+"/"+r.routineId(), retained(r, "도용")).andExpect(status().isNotFound());
        deleteRoutine(r.routineId(), r.revision()).andExpect(status().isNotFound());
        assertEquals(r, service.detail(principal, r.routineId()));
    }

    @Test void withdrawnAndDeletedUsersAndBadTokensAreRejected() throws Exception {
        read(PATH+"?page=abc").andExpect(status().isBadRequest());
        mvc.perform(get(PATH).header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        user.withdraw(); users.saveAndFlush(user);
        read(PATH).andExpect(status().isForbidden());
        read(TEMPLATES).andExpect(status().isForbidden());
        write(HttpMethod.POST, PATH, draft()).andExpect(status().isForbidden());
        token = tokens.createAccessToken(Long.MAX_VALUE, "deleted@example.com", Role.ROLE_USER);
        read(PATH).andExpect(status().isUnauthorized());
    }

    @Test void fullReplacementReordersRetainsAddsAndRemovesStableItems() throws Exception {
        var r = create();
        var original = r.items();
        var changes = List.of(new RoutineWriteRequest.Item(original.get(2).routineItemId(), ExerciseType.PLANK,
                        original.get(2).goal(), 1000L), repetition(original.get(0).routineItemId(), ExerciseType.SQUAT, 4, 12),
                repetition(null, ExerciseType.LUNGE, 1, 5));
        var changed = result(write(HttpMethod.PUT, PATH+"/"+r.routineId(),
                new RoutineWriteRequest("새 순서", r.revision(), changes)).andExpect(status().isOk()));
        assertEquals(r.revision()+1, changed.revision());
        assertEquals(original.get(2).routineItemId(), changed.items().getFirst().routineItemId());
        assertEquals(original.getFirst().routineItemId(), changed.items().get(1).routineItemId());
        assertTrue(changed.items().stream().noneMatch(i -> i.routineItemId().equals(original.get(1).routineItemId())));
        assertEquals(List.of(1,2,3), changed.items().stream().map(RoutineResponse.Item::position).toList());
        assertEquals(changed, result(read(PATH+"/"+r.routineId())));
        // A detached definition response remains unchanged, as required for future snapshot copying.
        assertEquals(3, r.items().getFirst().goal().setCount());
        assertEquals("내 루틴", r.name());
    }

    @Test void invalidGoalValuesLimitsAndForeignItemIdsDoNotMutateDefinitions() throws Exception {
        var invalid = new ArrayList<RoutineWriteRequest>();
        invalid.add(new RoutineWriteRequest("", null, draft().items()));
        invalid.add(new RoutineWriteRequest("x".repeat(101), null, draft().items()));
        invalid.add(new RoutineWriteRequest(" leading", null, draft().items()));
        invalid.add(new RoutineWriteRequest("a\nb", null, draft().items()));
        invalid.add(new RoutineWriteRequest("x", null, List.of()));
        invalid.add(new RoutineWriteRequest("x", null, null));
        invalid.add(new RoutineWriteRequest("x", null, Collections.nCopies(101, plank())));
        invalid.add(new RoutineWriteRequest("x", 0L, draft().items()));
        var badItems = Arrays.asList(null, repetition(null, ExerciseType.SQUAT, 0, 1),
                repetition(null, ExerciseType.SQUAT, 1, 0), repetition(null, ExerciseType.SQUAT, -1, 1),
                repetition(null, ExerciseType.SQUAT, Integer.MAX_VALUE, 2),
                new RoutineWriteRequest.Item(null, ExerciseType.SQUAT, new RoutineWriteRequest.Goal(1, null, 1L), 0L),
                new RoutineWriteRequest.Item(null, ExerciseType.PLANK, new RoutineWriteRequest.Goal(1, 0, 1L), 0L),
                new RoutineWriteRequest.Item(null, ExerciseType.PLANK, new RoutineWriteRequest.Goal(1, null, 0L), 0L),
                new RoutineWriteRequest.Item(null, ExerciseType.PLANK, new RoutineWriteRequest.Goal(2, null, Long.MAX_VALUE), 0L),
                new RoutineWriteRequest.Item(null, ExerciseType.PLANK, null, 0L),
                new RoutineWriteRequest.Item(null, null, new RoutineWriteRequest.Goal(1, 1, null), 0L),
                new RoutineWriteRequest.Item(null, ExerciseType.PLANK, plank().goal(), -1L),
                new RoutineWriteRequest.Item(null, ExerciseType.PLANK, plank().goal(), null),
                repetition("client-chosen-id", ExerciseType.SQUAT, 1, 1));
        for (var item : badItems) invalid.add(new RoutineWriteRequest("x", null, Collections.singletonList(item)));
        for (var body : invalid) write(HttpMethod.POST, PATH, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        read(PATH).andExpect(jsonPath("$.totalElements").value(0));
        var r = create();
        var other = create();
        var foreign = retained(other, "x");
        write(HttpMethod.PUT, PATH+"/"+r.routineId(), foreign).andExpect(status().isBadRequest());
        var one = retained(r, "x").items().getFirst();
        write(HttpMethod.PUT, PATH+"/"+r.routineId(), new RoutineWriteRequest("x", r.revision(), List.of(one,one)))
                .andExpect(status().isBadRequest());
        assertEquals(r, service.detail(principal, r.routineId()));
        for (String query : List.of("?page=-1", "?size=0", "?size=101", "?size=NaN")) {
            read(PATH+query).andExpect(status().isBadRequest());
            read(TEMPLATES+query).andExpect(status().isBadRequest());
        }
    }

    @Test void templateCopiesArePrivateIndependentAndPublishedOnly() throws Exception {
        // Approved product content does not exist: these are test-only fixtures.
        var template = templates.saveAndFlush(new RoutineTemplateEntity("테스트 전용", true, draft().items()));
        var hidden = templates.saveAndFlush(new RoutineTemplateEntity("비공개 fixture", false, draft().items()));
        read(TEMPLATES).andExpect(status().isOk());
        read(TEMPLATES).andExpect(jsonPath("$.content[*].templateId",
                org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(hidden.getId().intValue()))));
        read(TEMPLATES+"/"+template.getId()).andExpect(jsonPath("$.name").value("테스트 전용"));
        read(TEMPLATES+"/"+hidden.getId()).andExpect(status().isNotFound());
        write(HttpMethod.POST, TEMPLATES+"/"+hidden.getId()+"/copies", new RoutineCopyRequest("복사", 0L))
                .andExpect(status().isNotFound());
        write(HttpMethod.POST, TEMPLATES+"/"+template.getId()+"/copies", new RoutineCopyRequest("복사", 1L))
                .andExpect(status().isConflict());
        var copy = result(write(HttpMethod.POST, TEMPLATES+"/"+template.getId()+"/copies",
                new RoutineCopyRequest("내 복사본", template.getRevision())).andExpect(status().isCreated()));
        assertEquals(template.getId(), copy.sourceTemplateId());
        var second = result(write(HttpMethod.POST, TEMPLATES+"/"+template.getId()+"/copies",
                new RoutineCopyRequest("두 번째", template.getRevision())).andExpect(status().isCreated()));
        assertNotEquals(copy.items().getFirst().routineItemId(), second.items().getFirst().routineItemId());
        var templateBefore = service.template(principal, template.getId());
        assertNotEquals(templateBefore.items().getFirst().routineItemId(), copy.items().getFirst().routineItemId());
        write(HttpMethod.PUT, PATH+"/"+copy.routineId(), retained(copy, "개인 수정")).andExpect(status().isOk());
        assertEquals(templateBefore, service.template(principal, template.getId()));
        assertEquals("두 번째", service.detail(principal, second.routineId()).name());
        deleteRoutine(copy.routineId(), copy.revision()+1).andExpect(status().isNoContent());
        assertEquals(templateBefore, service.template(principal, template.getId()));
    }

    @Test void staleAndConcurrentEditsAndDeletionCannotSilentlyOverwrite() throws Exception {
        var r = create();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (String name : List.of("수정 A", "수정 B")) futures.add(pool.submit(() -> {
                start.await();
                return write(HttpMethod.PUT, PATH+"/"+r.routineId(), retained(r, name)).andReturn().getResponse().getStatus();
            }));
            start.countDown();
            var statuses = new ArrayList<Integer>();
            for (var f : futures) statuses.add(f.get(30, TimeUnit.SECONDS));
            Collections.sort(statuses);
            assertEquals(List.of(200,409), statuses);
            deleteRoutine(r.routineId(), r.revision()).andExpect(status().isConflict());
            assertEquals(1, service.detail(principal, r.routineId()).revision());
        } finally { pool.shutdownNow(); }
    }

    @Test void laterTemplateContentChangesDoNotRewriteExistingCopies() {
        var template = templates.saveAndFlush(new RoutineTemplateEntity("template fixture", true, draft().items()));
        var copy = service.copy(principal, template.getId(), new RoutineCopyRequest("first copy", template.getRevision()));
        // Simulates a reviewed content import in another transaction, not a public template editing API.
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            em.createNativeQuery("update routine_template_items set repetitions_per_set=99 where template_id=:id and item_position=1")
                    .setParameter("id", template.getId()).executeUpdate();
            em.createNativeQuery("update routine_templates set revision=revision+1 where id=:id")
                    .setParameter("id", template.getId()).executeUpdate();
        });
        assertEquals(copy, service.detail(principal, copy.routineId()));
        assertEquals(10, copy.items().getFirst().goal().repetitionsPerSet());
        var fresh = service.template(principal, template.getId());
        var next = service.copy(principal, template.getId(), new RoutineCopyRequest("next copy", fresh.revision()));
        assertEquals(99, next.items().getFirst().goal().repetitionsPerSet());
    }

    @Test void concurrentUpdateAndDeleteHaveOneWinner() throws Exception {
        var r = create();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var start = new CountDownLatch(1);
            var update = pool.submit(() -> {
                start.await(); return write(HttpMethod.PUT, PATH+"/"+r.routineId(), retained(r, "경합"))
                        .andReturn().getResponse().getStatus();
            });
            var deletion = pool.submit(() -> {
                start.await(); return deleteRoutine(r.routineId(), r.revision()).andReturn().getResponse().getStatus();
            });
            start.countDown();
            int a = update.get(30, TimeUnit.SECONDS), b = deletion.get(30, TimeUnit.SECONDS);
            assertTrue((a == 200 && b == 409) || (a == 404 && b == 204), a+"/"+b);
        } finally { pool.shutdownNow(); }
    }

    @Test void softDeletionPreservesDefinitionAndExistingExerciseRecords() throws Exception {
        var r = create();
        var saved = records.create(principal, "before-delete", new ExerciseRecordCreateRequest(ExerciseType.SQUAT,
                java.time.Instant.parse("2026-11-10T00:00:00Z"), java.time.Instant.parse("2026-11-10T00:01:00Z"),
                60000L, 10, null, null, List.of()));
        var storedBeforeDeletion = records.detail(principal, saved.recordId());
        mvc.perform(delete(PATH+"/"+r.routineId()).header("Authorization", "Bearer "+token)).andExpect(status().isBadRequest());
        deleteRoutine(r.routineId(), r.revision()).andExpect(status().isNoContent());
        read(PATH+"/"+r.routineId()).andExpect(status().isNotFound());
        read(PATH).andExpect(jsonPath("$.totalElements").value(0));
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var tombstone = routines.findById(r.routineId()).orElseThrow();
            assertEquals(r.items().size(), tombstone.getItems().size());
            assertEquals(r.name(), tombstone.getName());
        });
        assertEquals(storedBeforeDeletion, records.detail(principal, saved.recordId()));
        write(HttpMethod.PUT, PATH+"/"+r.routineId(), retained(r, "復活")).andExpect(status().isNotFound());
        // No execution history exists yet; this does not verify a real execution/snapshot FK.
    }

    @Test void executionGuardBoundaryRejectsDeletionWithoutChangingRevision() throws Exception {
        var r = create();
        guard.blocked.add(r.routineId());
        try {
            deleteRoutine(r.routineId(), r.revision()).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ROUTINE_HAS_ACTIVE_EXECUTION"));
            assertEquals(r, service.detail(principal, r.routineId()));
        } finally { guard.blocked.remove(r.routineId()); }
        deleteRoutine(r.routineId(), r.revision()).andExpect(status().isNoContent());
    }

    @Test void transactionFailureRollsBackCreateUpdateAndDeletionTogether() throws Exception {
        var r = create();
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {
            service.create(principal, draft());
            service.update(principal, r.routineId(), retained(r, "rollback"));
            status.setRollbackOnly();
        });
        assertEquals(r, service.detail(principal, r.routineId()));
        assertEquals(1, service.list(principal,0,20).totalElements());
        tx.executeWithoutResult(status -> {
            service.delete(principal, r.routineId(), r.revision());
            status.setRollbackOnly();
        });
        assertEquals(r, service.detail(principal, r.routineId()));
    }
}
