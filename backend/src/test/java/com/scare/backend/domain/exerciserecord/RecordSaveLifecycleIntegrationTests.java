package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.dto.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.security.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class RecordSaveLifecycleIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired ExerciseRecordRepository records;
    @Autowired RecordSaveClosureRepository closures;
    @Autowired ExerciseRecordService service;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JsonMapper mapper;
    MockMvc mvc;
    UserEntity user;
    String token;
    JwtPrincipal principal;
    static final String PATH = "/api/v1/exercise-records";
    static final String CANDIDATES = PATH + "/save-candidates/";
    static final String BODY = ExerciseRecordIntegrationTests.BODY;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        token = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
        principal = new JwtPrincipal(user.getId(), user.getEmail(), user.getRole());
    }
    ResultActions create(String key, String body) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", "Bearer "+token).header("X-Candidate-Id", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
    ResultActions read(String key) throws Exception {
        return mvc.perform(get(CANDIDATES+key).header("Authorization", "Bearer "+token));
    }
    ResultActions discard(String key) throws Exception {
        return mvc.perform(post(CANDIDATES+key+"/discard").header("Authorization", "Bearer "+token));
    }
    ExerciseRecordCreateRequest savedRequest() { return mapper.readValue(BODY, ExerciseRecordCreateRequest.class); }

    @Test void unknownReadIsNotTerminalAndLostSaveResponseCanBeRecovered() throws Exception {
        read("lost").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OUTCOME_UNKNOWN"))
                .andExpect(jsonPath("$.recordId").isEmpty()).andExpect(jsonPath("$.closedAt").isEmpty());
        assertTrue(closures.findByOwnerIdAndCandidateId(user.getId(), "lost").isEmpty());
        create("lost", BODY).andExpect(status().isCreated()); // Response intentionally ignored.
        var record = records.findByOwnerIdAndCandidateId(user.getId(), "lost").orElseThrow();
        read("lost").andExpect(jsonPath("$.status").value("SAVED"))
                .andExpect(jsonPath("$.recordId").value(record.getId()));
        create("lost", BODY).andExpect(status().isCreated()).andExpect(jsonPath("$.recordId").value(record.getId()));
        create("lost", BODY.replace(":10", ":11")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXERCISE_RECORD_IDEMPOTENCY_CONFLICT"));
        discard("lost").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SAVED"))
                .andExpect(jsonPath("$.recordId").value(record.getId()));
        assertTrue(closures.findByOwnerIdAndCandidateId(user.getId(), "lost").isEmpty());
    }

    @Test void duplicateClosureIsStableAndRejectsEveryLateSaveAttempt() throws Exception {
        String first = discard("closed").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_SAVED_CONFIRMED"))
                .andExpect(jsonPath("$.recordId").isEmpty()).andReturn().getResponse().getContentAsString();
        assertEquals(mapper.readTree(first), mapper.readTree(discard("closed").andReturn().getResponse().getContentAsString()));
        read("closed").andExpect(jsonPath("$.status").value("NOT_SAVED_CONFIRMED"));
        for (String body : List.of(BODY, BODY.replace(":10", ":11"))) {
            mvc.perform(post(PATH).header("Authorization", "Bearer "+token).header("X-Candidate-Id", "closed")
                    .header("X-Request-Id", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXERCISE_RECORD_CANDIDATE_CLOSED"));
        }
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), "closed").isEmpty());
        create("new-workout-result", BODY).andExpect(status().isCreated());
    }

    @Test void candidatesArePrivateToAuthenticatedOwner() throws Exception {
        create("private", BODY).andExpect(status().isCreated());
        String ownerToken = token;
        var other = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        token = tokens.createAccessToken(other.getId(), other.getEmail(), other.getRole());
        read("private").andExpect(jsonPath("$.status").value("OUTCOME_UNKNOWN"));
        discard("private").andExpect(jsonPath("$.status").value("NOT_SAVED_CONFIRMED"));
        token = ownerToken;
        read("private").andExpect(jsonPath("$.status").value("SAVED"));
        for (String verb : List.of("GET", "POST")) {
            String path = CANDIDATES+"private"+(verb.equals("POST") ? "/discard" : "");
            mvc.perform(request(org.springframework.http.HttpMethod.valueOf(verb), path)).andExpect(status().isUnauthorized());
            mvc.perform(request(org.springframework.http.HttpMethod.valueOf(verb), path)
                    .header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        }
        for (String key : List.of("bad!", "x".repeat(129))) {
            read(key).andExpect(status().isBadRequest());
            discard(key).andExpect(status().isBadRequest());
        }
        user.withdraw(); users.saveAndFlush(user);
        read("private").andExpect(status().isForbidden());
        discard("private").andExpect(status().isForbidden());
    }

    @Test void historicalRecordWithoutClosureMetadataStillWins() throws Exception {
        var old = records.saveAndFlush(new ExerciseRecordEntity(user, "legacy", savedRequest().startedAt(), BODY));
        discard("legacy").andExpect(jsonPath("$.status").value("SAVED"))
                .andExpect(jsonPath("$.recordId").value(old.getId()));
        create("legacy", BODY).andExpect(status().isCreated()).andExpect(jsonPath("$.recordId").value(old.getId()));
    }

    @Test void concurrentSaveAndClosureAlwaysChooseOneCommittedResult() throws Exception {
        var pool = Executors.newFixedThreadPool(6);
        try {
            for (int round = 0; round < 12; round++) {
                String key = "race-"+round;
                var gate = new CountDownLatch(1);
                List<Future<RecordSaveCandidateResponse.Status>> tasks = new ArrayList<>();
                for (int i = 0; i < 6; i++) {
                    boolean save = i % 2 == 0;
                    tasks.add(pool.submit(() -> {
                        assertTrue(gate.await(10, TimeUnit.SECONDS));
                        if (!save) return service.discard(principal, key).status();
                        try {
                            service.create(principal, key, savedRequest());
                            return RecordSaveCandidateResponse.Status.SAVED;
                        } catch (ApiException ex) {
                            assertEquals("EXERCISE_RECORD_CANDIDATE_CLOSED", ex.getCode());
                            return RecordSaveCandidateResponse.Status.NOT_SAVED_CONFIRMED;
                        }
                    }));
                }
                gate.countDown();
                var finalResult = tasks.getFirst().get(30, TimeUnit.SECONDS);
                for (var task : tasks) assertEquals(finalResult, task.get(30, TimeUnit.SECONDS));
                assertEquals(finalResult, service.candidate(principal, key).status());
                assertNotEquals(records.findByOwnerIdAndCandidateId(user.getId(), key).isPresent(),
                        closures.findByOwnerIdAndCandidateId(user.getId(), key).isPresent());
            }
        } finally { pool.shutdownNow(); }
    }

    @Test void rollbackAfterFlushedSaveOrClosureLeavesUnknownAndAllowsRetry() {
        var tx = new TransactionTemplate(transactions);
        for (boolean save : List.of(true, false)) {
            String key = "rollback-"+save;
            assertThrows(IllegalStateException.class, () -> tx.executeWithoutResult(status -> {
                if (save) service.create(principal, key, savedRequest()); else service.discard(principal, key);
                throw new IllegalStateException("Simulated failure after flush, before commit");
            }));
            assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), key).isEmpty());
            assertTrue(closures.findByOwnerIdAndCandidateId(user.getId(), key).isEmpty());
            assertEquals(RecordSaveCandidateResponse.Status.OUTCOME_UNKNOWN, service.candidate(principal, key).status());
            assertNotNull(service.create(principal, key, savedRequest()).recordId());
        }
    }

    @Test void waitingCompetitorUsesCommittedStateAfterFirstWriterRollsBack() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            for (boolean firstSaves : List.of(true, false)) {
                String key = "rollback-race-"+firstSaves;
                var flushed = new CountDownLatch(1);
                var release = new CountDownLatch(1);
                var competing = new CountDownLatch(1);
                var first = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                    if (firstSaves) service.create(principal, key, savedRequest()); else service.discard(principal, key);
                    flushed.countDown();
                    try { assertTrue(release.await(10, TimeUnit.SECONDS)); }
                    catch (InterruptedException e) { throw new RuntimeException(e); }
                    tx.setRollbackOnly();
                }));
                try {
                    assertTrue(flushed.await(10, TimeUnit.SECONDS));
                    var second = pool.submit(() -> {
                        competing.countDown();
                        if (firstSaves) return service.discard(principal, key).status();
                        service.create(principal, key, savedRequest());
                        return RecordSaveCandidateResponse.Status.SAVED;
                    });
                    assertTrue(competing.await(10, TimeUnit.SECONDS));
                    // The first transaction still owns the database lock after flush.
                    assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
                    release.countDown();
                    first.get(30, TimeUnit.SECONDS);
                    var expected = firstSaves ? RecordSaveCandidateResponse.Status.NOT_SAVED_CONFIRMED
                            : RecordSaveCandidateResponse.Status.SAVED;
                    assertEquals(expected, second.get(30, TimeUnit.SECONDS));
                    assertEquals(expected, service.candidate(principal, key).status());
                } finally { release.countDown(); }
            }
        } finally { pool.shutdownNow(); }
    }

    @Test void databaseEnforcesUniqueClosureIdentityAndTransactionFailureDoesNotReopenIt() {
        var closed = service.discard(principal, "unique");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> closures.saveAndFlush(new RecordSaveClosureEntity(user, "unique")));
        assertEquals(closed, service.candidate(principal, "unique"));
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), "unique").isEmpty());
    }
}
