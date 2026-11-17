package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.user.*;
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
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ExerciseRecordIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired ExerciseRecordRepository records;
    @Autowired ExerciseRecordService service;
    @Autowired PlatformTransactionManager transactions;
    MockMvc mvc; UserEntity user; String token;
    static final String PATH = "/api/v1/exercise-records";
    static final String BODY = """
        {"exerciseType":"SQUAT","startedAt":"2026-11-02T09:00:00Z","endedAt":"2026-11-02T09:02:00Z",
        "durationMs":120000,"repetitionCount":10,"holdDurationMs":null,"score":null,"feedbackCodes":[]}
        """;
    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        token = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
    }
    ResultActions create(String key, String body) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", "Bearer "+token).header("X-Candidate-Id",key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
    long id(ResultActions result) throws Exception {
        Number id = com.jayway.jsonpath.JsonPath.read(result.andReturn().getResponse().getContentAsString(),"$.recordId");
        return id.longValue();
    }
    @Test void createRetryListDetailAndConflict() throws Exception {
        String key=UUID.randomUUID().toString();
        long id=id(create(key,BODY).andExpect(status().isCreated()));
        assertEquals(id,id(create(key,BODY).andExpect(status().isCreated())));
        create(key,BODY.replace(":10",":11")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXERCISE_RECORD_IDEMPOTENCY_CONFLICT"));
        mvc.perform(get(PATH).header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].recordId").value(id));
        mvc.perform(get(PATH+"/"+id).header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.repetitionCount").value(10)).andExpect(jsonPath("$.createdAt").isString());
    }
    @Test void plankAndLegacyBodyWork() throws Exception {
        String plank=BODY.replace("SQUAT","PLANK").replace("\"repetitionCount\":10","\"repetitionCount\":null")
                .replace("\"holdDurationMs\":null","\"holdDurationMs\":90000");
        create(UUID.randomUUID().toString(),plank).andExpect(status().isCreated())
                .andExpect(jsonPath("$.holdDurationMs").value(90000));
        mvc.perform(post(PATH).header("Authorization","Bearer "+token).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated());
    }
    @Test void ownershipAuthenticationWithdrawalAndPagination() throws Exception {
        long id=id(create("shared",BODY));
        UserEntity other=users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com","unused"));
        String otherToken=tokens.createAccessToken(other.getId(),other.getEmail(),other.getRole());
        mvc.perform(get(PATH+"/"+id).header("Authorization","Bearer "+otherToken)).andExpect(status().isNotFound());
        mvc.perform(get(PATH).header("Authorization","Bearer "+otherToken)).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization","Bearer invalid")).andExpect(status().isUnauthorized());
        for(String query:List.of("?page=-1","?size=101","?size=0","?page=abc"))
            mvc.perform(get(PATH+query).header("Authorization","Bearer "+token)).andExpect(status().isBadRequest());
        user.withdraw(); users.saveAndFlush(user);
        mvc.perform(get(PATH).header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
    }
    @Test void concurrentRetriesAndLostResponseProduceOneRow() throws Exception {
        String key=UUID.randomUUID().toString();
        ExecutorService pool=Executors.newFixedThreadPool(4);
        try {
            List<Future<Long>> results=new ArrayList<>();
            for(int i=0;i<4;i++) results.add(pool.submit(()->id(create(key,BODY).andExpect(status().isCreated()))));
            Set<Long> ids=new HashSet<>(); for(var f:results) ids.add(f.get(30,TimeUnit.SECONDS));
            assertEquals(1,ids.size());
            // Discard the first response, then replay as after a response loss.
            assertEquals(ids.iterator().next().longValue(),id(create(key,BODY)));
            assertEquals(1,records.findByOwnerId(user.getId(),org.springframework.data.domain.Pageable.unpaged()).getTotalElements());
        } finally { pool.shutdownNow(); }
    }
    @Test void outerRollbackLeavesNoRecord() {
        var request=tools.jackson.databind.json.JsonMapper.builder().build().readValue(BODY,
                com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest.class);
        new TransactionTemplate(transactions).executeWithoutResult(tx->{
            service.create(new JwtPrincipal(user.getId(),user.getEmail(),user.getRole()),"rollback",request);
            tx.setRollbackOnly();
        });
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(),"rollback").isEmpty());
    }
    @Test void invalidEnumOrdinalsAreRejectedInsteadOfSelectingAnExercise() throws Exception {
        create("numeric-type", BODY.replace("\"SQUAT\"", "0"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), "numeric-type").isEmpty());
    }

    @Test void invalidProductionRequestsNeverPersistRecords() throws Exception {
        for (String body : List.of(BODY.replace("SQUAT", "PUSHUP"),
                BODY.replace("120000", "-1"), BODY.replace("\"holdDurationMs\":null", "\"holdDurationMs\":0"),
                BODY.replace("09:02:00", "08:59:59"), "{}", "{")) {
            create("invalid", body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.timestamp").isString());
        }
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), "invalid").isEmpty());
    }

    @Test void paginationUsesStableOrderAndCorrectPageMetadata() throws Exception {
        long oldest = id(create("oldest", BODY));
        long first = id(create("same-time-first", BODY.replace("09:00:00", "09:01:00")));
        long last = id(create("same-time-last", BODY.replace("09:00:00", "09:01:00")));
        mvc.perform(get(PATH+"?page=0&size=2").header("Authorization", "Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.content[0].recordId").value(last))
                .andExpect(jsonPath("$.content[1].recordId").value(first));
        mvc.perform(get(PATH+"?page=1&size=2").header("Authorization", "Bearer "+token))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].recordId").value(oldest));
        mvc.perform(get(PATH+"?page=9&size=2").header("Authorization", "Bearer "+token))
                .andExpect(jsonPath("$.content.length()").value(0)).andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test void candidateIdentityIsScopedToOwnerAndDoesNotUseBodyUserId() throws Exception {
        long mine = id(create("same-candidate", BODY));
        String originalToken = token;
        UserEntity other = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        token = tokens.createAccessToken(other.getId(), other.getEmail(), other.getRole());
        String forged = BODY.replace("{", "{\"userId\":"+user.getId()+",");
        long theirs = id(create("same-candidate", forged));
        assertNotEquals(mine, theirs);
        mvc.perform(get(PATH+"/"+theirs).header("Authorization", "Bearer "+originalToken))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXERCISE_RECORD_NOT_FOUND"));
    }

    @Test void createAndDetailRejectWithdrawnAndDeletedUsers() throws Exception {
        long record = id(create("before-withdrawal", BODY));
        user.withdraw(); users.saveAndFlush(user);
        create("after-withdrawal", BODY).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USER_WITHDRAWN"));
        mvc.perform(get(PATH+"/"+record).header("Authorization", "Bearer "+token)).andExpect(status().isForbidden());
        String deletedToken = tokens.createAccessToken(Long.MAX_VALUE,"deleted@example.com",Role.ROLE_USER);
        mvc.perform(get(PATH).header("Authorization", "Bearer "+deletedToken)).andExpect(status().isUnauthorized());
    }

    @Test void changedAttemptHeaderStillUsesCandidateIdentityAndOriginalSnapshot() throws Exception {
        String key = "attempt-retry";
        long record = id(create(key, BODY));
        var original = records.findById(record).orElseThrow().getCreatedAt();
        mvc.perform(post(PATH).header("Authorization", "Bearer "+token).header("X-Candidate-Id",key)
                .header("X-Request-Id",UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.recordId").value(record));
        assertEquals(original, records.findById(record).orElseThrow().getCreatedAt());
        for(String invalid : List.of("", " ", "x".repeat(129)))
            create(invalid, BODY).andExpect(status().isBadRequest());
    }

    private static final String COMPLETE_DETAILS = """
        {"schemaVersion":1,"goal":{"setCount":2,"repetitionsPerSet":5,"holdDurationMsPerSet":null},
         "sets":[{"setNumber":1,"status":"COMPLETED","repetitionCount":5,"holdDurationMs":null},
                 {"setNumber":2,"status":"COMPLETED","repetitionCount":5,"holdDurationMs":null}],
         "endReason":"GOAL_COMPLETED"}
        """;

    private static String withDetails(String summary, String details) {
        String json = summary.strip();
        return json.substring(0, json.length() - 1) + ",\"sessionDetails\":" + details + "}";
    }

    @Test void historicalPayloadAndPreUpgradeCandidateRemainUncollectedAndImmutable() throws Exception {
        // Literal pre-upgrade payload inserted without using the new serializer.
        var old = records.saveAndFlush(new ExerciseRecordEntity(user, "historical",
                java.time.Instant.parse("2026-11-02T09:00:00Z"), BODY));
        var originalCreatedAt = records.findById(old.getId()).orElseThrow().getCreatedAt();
        mvc.perform(get(PATH+"/"+old.getId()).header("Authorization", "Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessionDetails").doesNotExist())
                .andExpect(jsonPath("$.repetitionCount").value(10));
        assertEquals(old.getId().longValue(), id(create("historical", BODY).andExpect(status().isCreated())));
        assertEquals(old.getId().longValue(), id(create("historical", withDetails(BODY, "null")).andExpect(status().isCreated())));
        create("historical", withDetails(BODY, COMPLETE_DETAILS)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXERCISE_RECORD_IDEMPOTENCY_CONFLICT"));
        assertEquals(BODY, records.findById(old.getId()).orElseThrow().getPayload());
        assertEquals(originalCreatedAt, records.findById(old.getId()).orElseThrow().getCreatedAt());
    }

    @Test void detailedRepetitionsRoundTripForAllSupportedTypesAndLegacyClientsKeepTheirFields() throws Exception {
        for (String type : List.of("SQUAT", "LUNGE", "PUSH_UP")) {
            String body = withDetails(BODY.replace("SQUAT", type), COMPLETE_DETAILS);
            long record = id(create(type, body).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.sessionDetails.goal.setCount").value(2))
                    .andExpect(jsonPath("$.sessionDetails.sets.length()").value(2))
                    .andExpect(jsonPath("$.sessionDetails.endReason").value("GOAL_COMPLETED")));
            assertEquals(record, id(create(type, body).andExpect(status().isCreated())));
            mvc.perform(get(PATH+"/"+record).header("Authorization", "Bearer "+token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.exerciseType").value(type))
                    .andExpect(jsonPath("$.sessionDetails.sets[1].repetitionCount").value(5))
                    .andExpect(jsonPath("$.repetitionCount").value(10)).andExpect(jsonPath("$.holdDurationMs").isEmpty())
                    .andExpect(jsonPath("$.createdAt").isString());
            // The same aggregate with different goals is still a different candidate payload.
            create(type, body.replace("\"repetitionsPerSet\":5", "\"repetitionsPerSet\":4"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXERCISE_RECORD_IDEMPOTENCY_CONFLICT"));
            create(type, BODY.replace("SQUAT", type)).andExpect(status().isConflict());
        }
        mvc.perform(get(PATH).header("Authorization", "Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].sessionDetails.schemaVersion").value(1));
    }

    @Test void partialZeroEmptyAndUncollectedDetailsAreStoredWithoutInference() throws Exception {
        String partial = COMPLETE_DETAILS.replace("\"setCount\":2", "\"setCount\":3")
                .replace("\"setNumber\":2,\"status\":\"COMPLETED\",\"repetitionCount\":5",
                         "\"setNumber\":2,\"status\":\"PARTIAL\",\"repetitionCount\":0")
                .replace("GOAL_COMPLETED", "PARTIAL_RECORD_SAVED");
        create("partial-zero", withDetails(BODY.replace("\"repetitionCount\":10", "\"repetitionCount\":5"), partial))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sessionDetails.sets[1].repetitionCount").value(0))
                .andExpect(jsonPath("$.sessionDetails.sets[1].status").value("PARTIAL"));
        String positive = partial.replace("\"status\":\"PARTIAL\",\"repetitionCount\":0", "\"status\":\"PARTIAL\",\"repetitionCount\":2");
        create("partial-positive", withDetails(BODY.replace("\"repetitionCount\":10", "\"repetitionCount\":7"), positive))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.repetitionCount").value(7));
        create("empty", withDetails(BODY.replace("\"repetitionCount\":10", "\"repetitionCount\":0"),
                "{\"schemaVersion\":1,\"sets\":[],\"endReason\":\"PARTIAL_RECORD_SAVED\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sessionDetails.sets").isArray())
                .andExpect(jsonPath("$.sessionDetails.sets.length()").value(0))
                .andExpect(jsonPath("$.sessionDetails.goal").isEmpty());
        create("unknown", withDetails(BODY, "{\"schemaVersion\":1}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sessionDetails.sets").isEmpty())
                .andExpect(jsonPath("$.sessionDetails.endReason").isEmpty());
    }

    @Test void plankPartialDetailsKeepMillisecondsAndNullRepetitions() throws Exception {
        String plank = BODY.replace("SQUAT", "PLANK").replace("\"repetitionCount\":10", "\"repetitionCount\":null")
                .replace("\"holdDurationMs\":null", "\"holdDurationMs\":30500");
        String details = """
            {"schemaVersion":1,"goal":{"setCount":2,"repetitionsPerSet":null,"holdDurationMsPerSet":30000},
             "sets":[{"setNumber":1,"status":"COMPLETED","repetitionCount":null,"holdDurationMs":30000},
                     {"setNumber":2,"status":"PARTIAL","repetitionCount":null,"holdDurationMs":500}],
             "endReason":"PARTIAL_RECORD_SAVED"}
            """;
        String body = withDetails(plank, details);
        long record = id(create("plank-details", body).andExpect(status().isCreated()));
        mvc.perform(get(PATH+"/"+record).header("Authorization", "Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.holdDurationMs").value(30500))
                .andExpect(jsonPath("$.sessionDetails.sets[1].holdDurationMs").value(500))
                .andExpect(jsonPath("$.sessionDetails.sets[1].repetitionCount").isEmpty());
        create("bad-unit", withDetails(plank.replace("30500", "30"), details)).andExpect(status().isBadRequest());
        create("bad-null", withDetails(plank, details.replace("\"repetitionCount\":null", "\"repetitionCount\":0")))
                .andExpect(status().isBadRequest());
        String zero = "{\"schemaVersion\":1,\"sets\":[{\"setNumber\":1,\"status\":\"PARTIAL\",\"repetitionCount\":null,\"holdDurationMs\":0}],\"endReason\":\"PARTIAL_RECORD_SAVED\"}";
        create("plank-zero", withDetails(plank.replace("30500", "0"), zero)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionDetails.sets[0].holdDurationMs").value(0));
        String complete = details.replace("\"status\":\"PARTIAL\"", "\"status\":\"COMPLETED\"")
                .replace("\"holdDurationMs\":500", "\"holdDurationMs\":30000")
                .replace("PARTIAL_RECORD_SAVED", "GOAL_COMPLETED");
        create("plank-complete", withDetails(plank.replace("30500", "60000"), complete))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.holdDurationMs").value(60000))
                .andExpect(jsonPath("$.sessionDetails.endReason").value("GOAL_COMPLETED"));
    }

    @Test void invalidDetailedRequestsAreRejectedBeforePersistence() throws Exception {
        for (String details : List.of(COMPLETE_DETAILS.replace("\"schemaVersion\":1", "\"schemaVersion\":2"),
                COMPLETE_DETAILS.replace("\"setNumber\":2", "\"setNumber\":1"),
                COMPLETE_DETAILS.replace("\"status\":\"COMPLETED\"", "\"status\":0"),
                COMPLETE_DETAILS.replace("GOAL_COMPLETED", "RECORD_DISCARDED"),
                COMPLETE_DETAILS.replace("GOAL_COMPLETED", "UNKNOWN"),
                COMPLETE_DETAILS.replace("\"repetitionCount\":5", "\"repetitionCount\":4"),
                "{\"schemaVersion\":1,\"sets\":[null]}")) {
            create("invalid-details", withDetails(BODY, details)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), "invalid-details").isEmpty());
    }

    @Test void detailedConcurrentRetriesWriteOnceAndMixedOldNewSnapshotsConflict() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = withDetails(BODY, COMPLETE_DETAILS);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Long>> results = new ArrayList<>();
            for (int i = 0; i < 4; i++) results.add(pool.submit(() -> id(create(key, body).andExpect(status().isCreated()))));
            Set<Long> ids = new HashSet<>();
            for (var future : results) ids.add(future.get(30, TimeUnit.SECONDS));
            assertEquals(1, ids.size());
            assertEquals(1, records.findByOwnerId(user.getId(), org.springframework.data.domain.Pageable.unpaged()).getTotalElements());
        } finally { pool.shutdownNow(); }

        String mixedKey = UUID.randomUUID().toString();
        ExecutorService mixed = Executors.newFixedThreadPool(2);
        try {
            var legacy = mixed.submit(() -> create(mixedKey, BODY).andReturn().getResponse().getStatus());
            var extended = mixed.submit(() -> create(mixedKey, body).andReturn().getResponse().getStatus());
            assertEquals(List.of(201, 409), java.util.stream.Stream.of(legacy.get(30, TimeUnit.SECONDS), extended.get(30, TimeUnit.SECONDS)).sorted().toList());
            assertEquals(2, records.findByOwnerId(user.getId(), org.springframework.data.domain.Pageable.unpaged()).getTotalElements());
        } finally { mixed.shutdownNow(); }
    }

    @Test void detailedServiceWriteRollsBackAndRejectsInvalidInternalCaller() {
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var request = mapper.readValue(withDetails(BODY, COMPLETE_DETAILS), com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest.class);
        var principal = new JwtPrincipal(user.getId(), user.getEmail(), user.getRole());
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            service.create(principal, "detail-rollback", request);
            tx.setRollbackOnly();
        });
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), "detail-rollback").isEmpty());
        var invalid = mapper.readValue(withDetails(BODY, COMPLETE_DETAILS.replace("\"schemaVersion\":1", "\"schemaVersion\":2")), com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest.class);
        assertThrows(com.scare.backend.global.error.ApiException.class, () -> service.create(principal, "invalid-internal", invalid));
        assertTrue(records.findByOwnerIdAndCandidateId(user.getId(), "invalid-internal").isEmpty());
    }

    @Test void detailedRecordsRetainAuthenticationOwnershipAndWithdrawalChecks() throws Exception {
        String body = withDetails(BODY, COMPLETE_DETAILS);
        long record = id(create("secured-details", body).andExpect(status().isCreated()));
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).header("Authorization", "Bearer invalid").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        UserEntity other = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        String otherToken = tokens.createAccessToken(other.getId(), other.getEmail(), other.getRole());
        mvc.perform(get(PATH+"/"+record).header("Authorization", "Bearer "+otherToken)).andExpect(status().isNotFound());
        user.withdraw(); users.saveAndFlush(user);
        create("withdrawn-details", body).andExpect(status().isForbidden());
        mvc.perform(get(PATH+"/"+record).header("Authorization", "Bearer "+token)).andExpect(status().isForbidden());
    }
}
