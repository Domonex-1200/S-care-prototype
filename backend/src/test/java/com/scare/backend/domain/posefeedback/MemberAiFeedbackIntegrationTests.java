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
            var content = Map.of("feedback", List.of(Map.of("kind", "COACHING", "evidenceIds", List.of(fact.path("evidenceId").asString()), "message", message)));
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
