package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.security.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"pose.ai.mode=member", "pose.evaluation.pilot-enabled=false", "pose.evaluation.scheduler-enabled=false",
        "AIPLUS_API_KEY=local-test-not-a-real-key", "AIPLUS_MODEL=gpt-6-sol", "spring.jpa.show-sql=false"})
class MemberAiFeedbackIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired UserService userService;
    @Autowired JwtTokenProvider tokens;
    @Autowired ExerciseRecordService records;
    @Autowired PoseEvaluationWorker worker;
    @Autowired PoseEvaluationService evaluations;
    @Autowired PoseEvaluationRepository jobs;
    @Autowired AiConsentService consents;
    @Autowired JsonMapper mapper;
    @MockitoBean PoseAiFeedbackProvider provider;
    MockMvc mvc;
    JwtPrincipal owner;
    String token;
    AtomicInteger calls;
    AtomicReference<Runnable> duringCall;
    AtomicReference<String> replyMode;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.test", "unused"));
        owner = new JwtPrincipal(user.getId(), user.getEmail(), user.getRole());
        token = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
        calls = new AtomicInteger(); duringCall = new AtomicReference<>(() -> {}); replyMode = new AtomicReference<>("valid");
        var adapter = new MemberGptFeedback(body -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "External HTTP cannot run inside DB transactions");
            calls.incrementAndGet(); duringCall.get().run();
            if (replyMode.get().equals("timeout")) throw new java.net.http.HttpTimeoutException("test");
            var envelope = mapper.readTree(body);
            assertEquals("gpt-6-sol", envelope.path("model").asString());
            assertFalse(envelope.path("stream").booleanValue());
            assertFalse(body.contains(owner.email())); assertFalse(body.contains("startedAt"));
            assertFalse(body.contains("recordId")); assertFalse(body.contains("ownerId")); assertFalse(body.contains("Bearer"));
            var input = mapper.readTree(envelope.path("messages").path(1).path("content").asString());
            var fact = input.path("evidence").path(0);
            String message = fact.path("allowedMessages").path(0).asString();
            if (replyMode.get().equals("invented")) message = "무릎 각도는 999도이며 진단이 필요합니다.";
            var content = Map.of("feedback", List.of(Map.of("kind", fact.path("kind").asString(),
                    "evidenceIds", List.of(fact.path("evidenceId").asString()), "message", message)));
            return new AiPlusFeedback.Reply(200, mapper.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", mapper.writeValueAsString(content)))))));
        }, "gpt-6-sol");
        var actual = new MemberFeedbackProvider(consents, adapter);
        when(provider.requiresConsent()).thenReturn(true);
        when(provider.generate(anyLong(), any(), nullable(PilotPoseScorer.Result.class), anyLong())).thenAnswer(i ->
                actual.generate(i.getArgument(0), i.getArgument(1), i.getArgument(2), i.getArgument(3)));
    }
    private long create(String type) throws Exception {
        var measurement = (ObjectNode) mapper.readTree(getClass().getResourceAsStream("/posefeedback/"+type.toLowerCase()+".json"));
        var set = (ObjectNode) measurement.path("sets").path(0).deepCopy();
        var kind = ExerciseType.valueOf(type);
        Long hold = kind == ExerciseType.PLANK ? set.path("acceptedHoldMs").longValue() : null;
        if (hold == null) {
            ObjectNode rep = (ObjectNode) set.path("repetitions").path(0).deepCopy();
            rep.put("repetitionNumber", 1); rep.put("incomplete", false);
            set.set("repetitions", mapper.createArrayNode().add(rep));
        }
        set.put("setNumber", 1); measurement.set("sets", mapper.createArrayNode().add(set));
        var details = new ExerciseSessionDetails(1, new ExerciseSessionDetails.Goal(1, hold == null ? 1 : null, hold),
                List.of(new ExerciseSessionDetails.SetResult(1, ExerciseSessionDetails.SetStatus.COMPLETED, hold == null ? 1 : null, hold)),
                ExerciseSessionDetails.EndReason.GOAL_COMPLETED);
        var start = Instant.parse("2026-11-17T01:00:00Z");
        var request = new ExerciseRecordCreateRequest(kind, start, start.plusSeconds(120), 120000L,
                hold == null ? 1 : null, hold, null, List.of(), details, measurement);
        return records.create(owner, UUID.randomUUID().toString(), request).recordId();
    }
    private String path(long id) { return "/api/v1/exercise-records/"+id+"/pose-evaluation"; }
    private void grant() { consents.update(owner, true, AiConsentService.POLICY_VERSION); }

    @Test void mixedViewsKeepAcceptedCountAndGenerateCoachingOnlyFromViewSpecificEvidence() throws Exception {
        grant();
        var measurements = mapper.readTree("""
            {"schemaVersion":2,"exerciseType":"SQUAT","measurementType":"REPETITIONS","sets":[{"setNumber":1,
              "repetitions":[
                {"repetitionNumber":1,"cameraView":"FRONT","incomplete":false,
                 "lowest":{"FRONT_KNEE_INWARD":20,"FRONT_KNEE_DIFFERENCE":8}},
                {"repetitionNumber":2,"cameraView":"SIDE","side":"LEFT","incomplete":false,
                 "lowest":{"KNEE":90,"HIP":95,"TRUNK_INCLINATION":20,"SHANK_INCLINATION":20}},
                {"repetitionNumber":3,"cameraView":"OBLIQUE","incomplete":false,"lowest":null}]}]}
            """);
        var details = new ExerciseSessionDetails(1, new ExerciseSessionDetails.Goal(1, 3, null),
                List.of(new ExerciseSessionDetails.SetResult(1, ExerciseSessionDetails.SetStatus.COMPLETED, 3, null)),
                ExerciseSessionDetails.EndReason.GOAL_COMPLETED);
        var started = Instant.parse("2026-11-17T01:00:00Z");
        var request = new ExerciseRecordCreateRequest(ExerciseType.SQUAT, started, started.plusSeconds(80), 80_000L,
                3, null, null, List.of(), details, null, measurements);
        var body = mapper.writeValueAsString(request);
        var saved = mvc.perform(post("/api/v1/exercise-records").header("Authorization", "Bearer " + token)
                .header("X-Candidate-Id", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.repetitionCount").value(3))
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(saved).path("recordId").longValue();
        worker.process(id);
        var evaluation = evaluations.get(owner, id, true);
        assertNull(evaluation.score());
        assertEquals(2, evaluation.viewScores().size());
        assertEquals(List.of(80.0, 100.0), evaluation.viewScores().stream().map(PilotPoseScorer.ViewScore::score).toList());
        assertEquals(PoseMeasurements.CameraView.OBLIQUE, evaluation.sets().getFirst().cameraViews().get(3));
        assertEquals(List.of(1, 2), evaluation.sets().getFirst().evaluatedRepetitionNumbers());
        assertEquals("READY", evaluation.aiStatus());
        assertEquals(MemberGptFeedback.PROMPT_VERSION, evaluation.promptVersion());
        assertTrue(evaluation.feedback().stream().filter(item -> item.kind().equals("NEXT_ACTION"))
                .anyMatch(item -> item.evidenceIds().equals(List.of("s1-r1-lowest-FRONT_KNEE_INWARD"))));
        var bad = body.replace("\"cameraView\":\"SIDE\"", "\"cameraView\":\"OBLIQUE\"");
        mvc.perform(post("/api/v1/exercise-records").header("Authorization", "Bearer " + token)
                .header("X-Candidate-Id", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(bad))
                .andExpect(status().isBadRequest());
    }

    @Test void memberCanReadReferenceTrendAndEvidenceWithoutSendingDataToAi() throws Exception {
        long id = create("SQUAT");
        mvc.perform(get(path(id)).param("includeAnalysis", "true").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approval").value("UNAPPROVED_PILOT"))
                .andExpect(jsonPath("$.rubricVersion").value(PilotPoseScorer.VERSION))
                .andExpect(jsonPath("$.sets[0].evaluatedRepetitionNumbers[0]").value(1))
                .andExpect(jsonPath("$.sets[0].repetitionScores[0].score").value(100.0))
                .andExpect(jsonPath("$.sets[0].evidence[0].referenceMaxDeg").value(100.0))
                .andExpect(jsonPath("$.sets[0].evidence[0].observedDeg").isNumber());
        mvc.perform(get("/api/v1/exercise-records").param("includePoseTrend", "true").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].poseTrend.score").isNumber())
                .andExpect(jsonPath("$.content[0].poseTrend.rubricVersion").value(PilotPoseScorer.VERSION))
                .andExpect(jsonPath("$.content[0].poseMeasurements").doesNotExist());
        assertEquals(0, calls.get());
        assertNull(jobs.findById(id).orElseThrow().resultJson);
    }

    @Test void earlierPushUpAdviceIsHiddenWithRevisedScoresUntilRegenerated() throws Exception {
        grant();
        long id = create("PUSH_UP");
        worker.process(id);
        var row = jobs.findById(id).orElseThrow();
        row.aiPromptVersion = "member-pose-ko-8";
        jobs.saveAndFlush(row);
        var refreshed = evaluations.get(owner, id, true);
        assertEquals("pilot-2", refreshed.rubricVersion());
        assertEquals("NOT_REQUESTED", refreshed.aiStatus());
        assertTrue(refreshed.feedback().isEmpty());
        evaluations.request(owner, id);
        worker.process(id);
        var regenerated = evaluations.get(owner, id, true);
        assertEquals("READY", regenerated.aiStatus());
        assertEquals(MemberGptFeedback.PROMPT_VERSION, regenerated.promptVersion());
    }

    @Test void aClearDeviationLowersTheRepetitionScoreAndGuidesTheNextAction() throws Exception {
        var request = mapper.readValue(getClass().getResourceAsStream("/posefeedback/squat-2x12-request.json"),
                ExerciseRecordCreateRequest.class);
        var reps = (ArrayNode) request.poseMeasurements().path("sets").path(0).path("repetitions");
        ((ObjectNode) reps.get(0).path("lowest")).put("KNEE", 90).put("HIP", 95)
                .put("TRUNK_INCLINATION", 20).put("SHANK_INCLINATION", 20);
        ((ObjectNode) reps.get(1).path("lowest")).put("KNEE", 118).put("HIP", 95)
                .put("TRUNK_INCLINATION", 20).put("SHANK_INCLINATION", 20);
        ((ObjectNode) reps.get(2)).put("incomplete", true);
        var full = ReferencePoseAnalysis.evaluate(request);
        var set = full.sets().getFirst();
        assertEquals(100, set.repetitionScores().get(0).score(), 0.001);
        assertEquals(70, set.repetitionScores().get(1).score(), 0.001);
        assertTrue(set.repetitionScores().stream().noneMatch(rep -> rep.repetitionNumber() == 3));
        assertEquals(1, MemberGptFeedback.facts(request).stream().filter(f -> f.kind().equals("NEXT_ACTION")).count());
    }

    @Test void repeatedMeasuredLossOutranksOneDeviationAndIgnoresUnmeasurableRepetitions() throws Exception {
        var request = mapper.readValue(getClass().getResourceAsStream("/posefeedback/squat-2x12-request.json"),
                ExerciseRecordCreateRequest.class);
        var sets = request.poseMeasurements().path("sets");
        for (var set : sets) {
            for (var rep : set.path("repetitions")) {
                ((ObjectNode) rep.path("lowest")).put("KNEE", 90).put("HIP", 95)
                        .put("TRUNK_INCLINATION", 20).put("SHANK_INCLINATION", 20);
            }
        }
        var reps = sets.path(0).path("repetitions");
        ((ObjectNode) reps.path(0).path("lowest")).put("KNEE", 130);
        ((ObjectNode) reps.path(1).path("lowest")).put("KNEE", 130);
        ((ObjectNode) reps.path(1)).put("incomplete", true);
        for (int rep = 2; rep <= 5; rep++) ((ObjectNode) reps.path(rep).path("lowest")).put("HIP", 135);

        var facts = MemberGptFeedback.facts(request);
        var focus = facts.stream().filter(fact -> fact.kind().equals("NEXT_ACTION")).findFirst().orElseThrow();
        assertEquals("HIP", focus.metric());
        assertEquals(4, focus.support().outside());
        assertEquals(23, focus.support().checked());
        assertNotEquals("HIP", facts.stream().filter(fact -> fact.kind().equals("STRENGTH")).findFirst().orElseThrow().metric());
    }

    @Test void fourExercisesRequireConsentThenPersistRealValidatedAdapterOutput() throws Exception {
        mvc.perform(get("/api/v1/users/me/ai-feedback-consent").header("Authorization", "Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.model").value("gpt-6-sol"));
        long first = create("SQUAT"); worker.process(first);
        assertEquals(0, calls.get()); assertEquals("CONSENT_REQUIRED", jobs.findById(first).orElseThrow().status);
        mvc.perform(post(path(first)).header("Authorization", "Bearer "+token)).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/users/me/ai-feedback-consent").header("Authorization", "Bearer "+token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true,\"policyVersion\":\"exercise-feedback-v1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        for (String type : List.of("SQUAT", "LUNGE", "PUSH_UP", "PLANK")) {
            long id = type.equals("SQUAT") ? first : create(type);
            mvc.perform(post(path(id)).header("Authorization", "Bearer "+token)).andExpect(status().isAccepted());
            worker.process(id);
            mvc.perform(get(path(id)).header("Authorization", "Bearer "+token)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.aiStatus").value("READY")).andExpect(jsonPath("$.score").isEmpty())
                    .andExpect(jsonPath("$.model").value("gpt-6-sol")).andExpect(jsonPath("$.feedback[0].message").isString());
            assertNotNull(jobs.findById(id).orElseThrow().aiJson);
            assertNull(records.detail(owner, id).score());
            evaluations.request(owner, id); worker.process(id);
        }
        assertEquals(4, calls.get());
    }
    @Test void revokeDuringRequestDiscardsLateResponseAndRegrantDoesNotReuseIt() throws Exception {
        grant(); long id = create("SQUAT");
        duringCall.set(() -> consents.update(owner, false, null)); worker.process(id);
        assertNull(jobs.findById(id).orElseThrow().aiJson);
        assertTrue(evaluations.get(owner, id).feedback().isEmpty());
        duringCall.set(() -> {}); grant(); evaluations.request(owner, id); worker.process(id);
        assertEquals("READY", evaluations.get(owner, id).aiStatus()); assertEquals(2, calls.get());
        consents.update(owner, false, null); assertNull(jobs.findById(id).orElseThrow().aiJson);
    }
    @Test void recurringOrLateIssueExplainsTheNextDrillUsingOnlyMeasuredRepetitions() throws Exception {
        grant();
        var fixture = mapper.readValue(getClass().getResourceAsStream("/posefeedback/squat-2x12-request.json"),
                ExerciseRecordCreateRequest.class);
        long id = records.create(owner, UUID.randomUUID().toString(), fixture).recordId();
        evaluations.request(owner, id);
        worker.process(id);
        var result = evaluations.get(owner, id);
        assertEquals(MemberGptFeedback.PROMPT_VERSION, result.promptVersion());
        var observation = result.feedback().stream().filter(item -> item.kind().equals("IMPROVEMENT")).findFirst().orElseThrow();
        assertTrue(observation.message().contains("2세트"));
        assertFalse(observation.message().contains("°"));
        assertTrue(result.feedback().stream().anyMatch(item -> item.kind().equals("NEXT_ACTION")
                && item.evidenceIds().equals(observation.evidenceIds())));
    }
    @Test void inventedAdviceNeverBecomesSuccessfulFeedbackAndRetryIsThrottled() throws Exception {
        grant(); replyMode.set("invented"); long id = create("PUSH_UP"); worker.process(id);
        assertEquals("INVALID_RESPONSE", evaluations.get(owner, id).aiStatus());
        assertTrue(evaluations.get(owner, id).feedback().isEmpty());
        mvc.perform(post(path(id)).header("Authorization", "Bearer "+token)).andExpect(status().isTooManyRequests());
        assertNotNull(records.detail(owner, id));
    }
    @Test void withdrawalDuringRequestPreventsPublicationAndOtherUsersCannotRead() throws Exception {
        grant(); long id = create("LUNGE");
        var other = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.test", "unused"));
        String otherToken = tokens.createAccessToken(other.getId(), other.getEmail(), other.getRole());
        mvc.perform(get(path(id)).header("Authorization", "Bearer "+otherToken)).andExpect(status().isNotFound());
        mvc.perform(post(path(id)).header("Authorization", "Bearer "+otherToken)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/users/me/ai-feedback-consent")).andExpect(status().isUnauthorized());
        duringCall.set(() -> userService.withdraw(owner)); worker.process(id);
        assertNull(jobs.findById(id).orElseThrow().aiJson);
    }
}
