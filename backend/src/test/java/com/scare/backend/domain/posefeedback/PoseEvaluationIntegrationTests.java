package com.scare.backend.domain.posefeedback;

import com.scare.backend.BackendApplication;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.security.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** Same HTTP + durable-worker scenario on file H2 and opt-in, pre-migrated PostgreSQL 5433. */
class PoseEvaluationIntegrationTests {
    @TempDir Path temporary;
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newHttpClient();
    private static final AtomicInteger AI_CALLS = new AtomicInteger();
    private static volatile String aiMode = "success";
    @TestConfiguration(proxyBeanMethods = false)
    static class MockAi {
        @Bean PoseAiFeedbackProvider mockFeedback() {
            var mapper = JsonMapper.builder().build();
            var adapter = new AiPlusFeedback(body -> {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "HTTP must be outside record/job transactions");
                AI_CALLS.incrementAndGet();
                if (aiMode.equals("timeout")) throw new java.net.http.HttpTimeoutException("test timeout");
                if (aiMode.equals("auth")) return new AiPlusFeedback.Reply(401, "");
                if (aiMode.equals("invalid")) return new AiPlusFeedback.Reply(200, "invalid");
                assertFalse(body.contains("recordId")); assertFalse(body.contains("ownerId"));
                assertFalse(body.contains("Bearer"));
                String content = """
                    {"summary":"2세트 3회차 무릎 깊이를 조절해 보세요.","feedback":[
                    {"kind":"IMPROVEMENT","evidenceIds":["s2-r3-lowest-KNEE"],"message":"편안한 범위에서 무릎을 조금 더 굽혀 주세요."}]}
                    """;
                if (aiMode.equals("opposite")) content = content.replace("편안한 범위에서 무릎을 조금 더 굽혀 주세요.", "무릎을 펴 보세요.");
                return new AiPlusFeedback.Reply(200, mapper.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", content))))));
            }, "mock-model");
            return (owner, request, score) -> adapter.generate(request.exerciseType().name(), score, new AiPlusFeedback.PublicationGate() {
                public AiPlusFeedback.Consent current() { return new AiPlusFeedback.Consent(true, 1); }
                public boolean publishIfCurrent(long generation, AiPlusFeedback.Result result) { return true; }
            });
        }
    }
    private ConfigurableApplicationContext start() {
        var args = new ArrayList<>(List.of("--server.port=0", "--pose.evaluation.pilot-enabled=true",
                "--pose.evaluation.scheduler-enabled=false", "--pose.ai.mode=disabled", "--logging.level.root=WARN"));
        if ("true".equals(System.getenv("SCARE_PG_VERIFY"))) {
            assertEquals("jdbc:postgresql://localhost:5433/scare_db", System.getenv("DB_URL"));
            args.addAll(List.of("--spring.profiles.active=postgresql", "--spring.jpa.hibernate.ddl-auto=validate"));
        } else {
            args.addAll(List.of("--spring.profiles.active=h2", "--spring.datasource.url=jdbc:h2:file:" + temporary.resolve("pose"),
                    "--spring.jpa.hibernate.ddl-auto=update", "--spring.jpa.show-sql=false"));
        }
        return new SpringApplicationBuilder(BackendApplication.class, MockAi.class).run(args.toArray(String[]::new));
    }
    private HttpResponse<String> request(ConfigurableApplicationContext context, String token, String method, String path, String key, String body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + context.getEnvironment().getProperty("local.server.port") + path))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json");
        if (key != null) b.header("X-Candidate-Id", key);
        return http.send(b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }
    private long create(ConfigurableApplicationContext c, String token, String key, String body) throws Exception {
        var response = request(c, token, "POST", "/api/v1/exercise-records", key, body);
        assertEquals(201, response.statusCode(), response.body());
        return mapper.readTree(response.body()).path("recordId").longValue();
    }
    @Test void measuredPostMockAiOwnerQueryAndRestartWithSingleDurableJob() throws Exception {
        String body;
        try (var s = getClass().getResourceAsStream("/posefeedback/squat-2x12-request.json")) { body = new String(Objects.requireNonNull(s).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); }
        String candidate = "pose-" + UUID.randomUUID();
        long owner = 0, otherOwner = 0, id = 0;
        JsonNode completed = null;
        int before = AI_CALLS.get();
        try {
            try (var c = start()) {
                var users = c.getBean(UserRepository.class);
                var user = users.saveAndFlush(new UserEntity(candidate + "@example.com", "unused")); owner = user.getId();
                var other = users.saveAndFlush(new UserEntity(candidate + "-other@example.com", "unused")); otherOwner = other.getId();
                var tokens = c.getBean(JwtTokenProvider.class);
                String token = tokens.createAccessToken(owner, user.getEmail(), user.getRole());
                String otherToken = tokens.createAccessToken(otherOwner, other.getEmail(), other.getRole());
                var api = request(c, token, "GET", "/v3/api-docs", null, null);
                assertEquals(200, api.statusCode());
                var specification = mapper.readTree(api.body());
                assertFalse(specification.path("paths").path("/api/v1/exercise-records/{recordId}/pose-evaluation").isMissingNode());
                assertEquals("object", specification.path("components").path("schemas").path("ExerciseRecordCreateRequest")
                        .path("properties").path("poseMeasurements").path("type").asString());
                boolean candidateHeader = false;
                for (var parameter : specification.path("paths").path("/api/v1/exercise-records").path("post").path("parameters"))
                    if (parameter.path("name").asString().equals("X-Candidate-Id")) candidateHeader = true;
                assertTrue(candidateHeader);
                assertEquals(200, request(c, token, "GET", "/swagger-ui/index.html", null, null).statusCode());
                var jobs = c.getBean(PoseEvaluationRepository.class);
                var principal = new JwtPrincipal(owner, user.getEmail(), user.getRole());
                var tx = new TransactionTemplate(c.getBean(PlatformTransactionManager.class));
                // Record+job rollback together; there is nothing for worker to dispatch.
                tx.executeWithoutResult(status -> {
                    c.getBean(ExerciseRecordService.class).create(principal, candidate + "-rollback", mapper.readValue(body, ExerciseRecordCreateRequest.class));
                    status.setRollbackOnly();
                });
                assertTrue(c.getBean(ExerciseRecordRepository.class).findByOwnerIdAndCandidateId(owner, candidate + "-rollback").isEmpty());
                c.getBean(PoseEvaluationWorker.class).runBatch(); assertEquals(before, AI_CALLS.get());
                var pool = Executors.newFixedThreadPool(4);
                try {
                    List<Future<Long>> retries = new ArrayList<>();
                    for (int i = 0; i < 4; i++) retries.add(pool.submit(() -> create(c, token, candidate, body)));
                    Set<Long> ids = new HashSet<>(); for (var retry : retries) ids.add(retry.get(30, TimeUnit.SECONDS));
                    assertEquals(1, ids.size()); id = ids.iterator().next();
                } finally { pool.shutdownNow(); }
                assertEquals(id, create(c, token, candidate, body));
                assertEquals(1, jobs.findAll().stream().filter(j -> j.ownerId.equals(user.getId())).count());
                String path = "/api/v1/exercise-records/" + id + "/pose-evaluation";
                assertEquals(404, request(c, otherToken, "GET", path, null, null).statusCode());
                assertEquals("QUEUED", mapper.readTree(request(c, token, "GET", path, null, null).body()).path("evaluationStatus").asString());
                assertEquals(409, request(c, token, "POST", "/api/v1/exercise-records", candidate, body.replace("120,", "121,")).statusCode());
                assertEquals(400, request(c, token, "POST", "/api/v1/exercise-records", candidate + "-bad", body.replace("120,", "181,")).statusCode());
                // Simulate interrupted worker after durable claim: expired lease must be reclaimed.
                final long recordId = id;
                tx.executeWithoutResult(status -> {
                    var row = jobs.lockById(recordId).orElseThrow(); row.status = "RUNNING";
                    row.leaseToken = UUID.randomUUID().toString(); row.leaseUntil = Instant.now().minusSeconds(1); row.attempts = 1;
                });
                var workers = Executors.newFixedThreadPool(2);
                try {
                    var w1 = workers.submit(() -> c.getBean(PoseEvaluationWorker.class).process(recordId));
                    var w2 = workers.submit(() -> c.getBean(PoseEvaluationWorker.class).process(recordId));
                    w1.get(30, TimeUnit.SECONDS); w2.get(30, TimeUnit.SECONDS);
                } finally { workers.shutdownNow(); }
                var response = request(c, token, "GET", path, null, null);
                assertEquals(200, response.statusCode()); completed = mapper.readTree(response.body());
                assertEquals("READY", completed.path("evaluationStatus").asString());
                assertEquals("READY", completed.path("aiStatus").asString()); assertEquals(99, completed.path("score").intValue());
                String advice = completed.path("feedback").path(0).path("message").asString();
                assertEquals("s2-r3-lowest-KNEE", completed.path("feedback").path(0).path("evidenceIds").path(0).asString());
                assertEquals("편안한 범위에서 무릎을 조금 더 굽혀 주세요.", advice);
                assertEquals(before + 1, AI_CALLS.get());
                try {
                    for (String mode : List.of("timeout", "auth", "opposite", "invalid")) {
                        aiMode = mode;
                        long failureId = create(c, token, candidate + "-" + mode, body);
                        c.getBean(PoseEvaluationWorker.class).process(failureId);
                        var failure = mapper.readTree(request(c, token, "GET", "/api/v1/exercise-records/" + failureId + "/pose-evaluation", null, null).body());
                        assertEquals(mode.equals("timeout") || mode.equals("auth") ? "RUNNING" : "READY", failure.path("evaluationStatus").asString());
                        assertEquals(99, failure.path("score").intValue());
                        assertEquals(mode.equals("timeout") || mode.equals("auth") ? "EXTERNAL_FAILURE" : "INVALID_RESPONSE", failure.path("aiStatus").asString());
                        assertTrue(failure.path("feedback").isEmpty());
                        assertTrue(mapper.readTree(request(c, token, "GET", "/api/v1/exercise-records/" + failureId, null, null).body()).path("score").isNull());
                    }
                } finally { aiMode = "success"; }
                var examples = Path.of("build/pose-feedback-examples"); Files.createDirectories(examples);
                Files.writeString(examples.resolve("evaluation-response.json"), response.body());
                // Legacy request keeps original score semantics and no evaluation job.
                var legacy = (tools.jackson.databind.node.ObjectNode) mapper.readTree(body); legacy.remove("poseMeasurements"); legacy.remove("sessionDetails"); legacy.put("score", 42);
                long legacyId = create(c, token, candidate + "-legacy", mapper.writeValueAsString(legacy));
                assertFalse(jobs.existsById(legacyId));
                assertEquals("NOT_APPLICABLE", mapper.readTree(request(c, token, "GET", "/api/v1/exercise-records/" + legacyId + "/pose-evaluation", null, null).body()).path("evaluationStatus").asString());
                assertEquals(legacyId, create(c, token, candidate + "-legacy", mapper.writeValueAsString(legacy)));
                legacy.putNull("poseMeasurements");
                assertEquals(legacyId, create(c, token, candidate + "-legacy", mapper.writeValueAsString(legacy)));
                var partial = (tools.jackson.databind.node.ObjectNode) mapper.readTree(body);
                ((tools.jackson.databind.node.ObjectNode) partial.path("sessionDetails")).put("endReason", "PARTIAL_RECORD_SAVED");
                ((tools.jackson.databind.node.ObjectNode) partial.path("sessionDetails").path("goal")).put("setCount", 3);
                long partialId = create(c, token, candidate + "-partial", mapper.writeValueAsString(partial));
                assertFalse(jobs.existsById(partialId));
                assertEquals(400, request(c, token, "POST", "/api/v1/exercise-records", candidate + "-missing-details",
                        mapper.writeValueAsString(((tools.jackson.databind.node.ObjectNode) mapper.readTree(body)).without("sessionDetails"))).statusCode());
            }
            try (var c = start()) {
                var user = c.getBean(UserRepository.class).findById(owner).orElseThrow();
                String token = c.getBean(JwtTokenProvider.class).createAccessToken(owner, user.getEmail(), user.getRole());
                var response = request(c, token, "GET", "/api/v1/exercise-records/" + id + "/pose-evaluation", null, null);
                assertEquals(200, response.statusCode()); assertEquals(completed, mapper.readTree(response.body()));
                assertEquals(id, create(c, token, candidate, body));
                c.getBean(PoseEvaluationWorker.class).runBatch(); assertEquals(before + 5, AI_CALLS.get());
            }
        } finally {
            if (owner != 0) try (var c = start()) {
                final long testOwner = owner, testOtherOwner = otherOwner;
                new TransactionTemplate(c.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
                    var records = c.getBean(ExerciseRecordRepository.class);
                    for (var record : records.findByOwnerId(testOwner, org.springframework.data.domain.Pageable.unpaged()).getContent()) {
                        c.getBean(PoseEvaluationRepository.class).findById(record.getId()).ifPresent(c.getBean(PoseEvaluationRepository.class)::delete);
                        records.deleteById(record.getId());
                    }
                    c.getBean(UserRepository.class).deleteById(testOwner);
                    if (testOtherOwner != 0) c.getBean(UserRepository.class).deleteById(testOtherOwner);
                });
            }
        }
    }
}
