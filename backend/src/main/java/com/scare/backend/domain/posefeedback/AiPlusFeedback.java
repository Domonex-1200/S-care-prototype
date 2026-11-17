package com.scare.backend.domain.posefeedback;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import static com.scare.backend.domain.posefeedback.PilotPoseScorer.Status.*;

/** Gateway adapter. Safe-by-default wiring and synthetic authorization live in AiPlusConfiguration. */
public final class AiPlusFeedback {
    public static final String PROMPT_VERSION = "pose-ko-2";
    static final URI ENDPOINT = URI.create("https://ai.tigrison.com/gateway/api-legacy/ai/chatgpt/completions");
    public enum State { READY, INSUFFICIENT_EVIDENCE, NO_CONSENT, STALE_CONSENT, EXTERNAL_FAILURE, INVALID_RESPONSE, CONFIGURATION_ERROR, SYNTHETIC_SCOPE_DENIED }
    public record Feedback(String kind, List<String> evidenceIds, String message) {}
    public record Result(State state, String summary, List<Feedback> feedback) {}
    public record Consent(boolean active, long generation) {}
    /** Persistent implementation must atomically check generation AND save under the account lock. */
    public interface PublicationGate {
        Consent current();
        boolean publishIfCurrent(long generation, Result result);
    }
    public record Reply(int status, String body) {}
    @FunctionalInterface public interface Transport { Reply post(String body) throws IOException, InterruptedException; }
    private final Transport transport;
    private final String model;
    private final JsonMapper mapper = JsonMapper.builder()
            .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    public AiPlusFeedback(Transport transport, String serverModel) {
        if (serverModel == null || serverModel.isBlank()) throw new IllegalArgumentException("Server model required");
        this.transport = Objects.requireNonNull(transport); this.model = serverModel;
    }
    public static Transport http(String serverApiKey) { return http(serverApiKey, ENDPOINT); }
    public static Transport http(String serverApiKey, Duration timeout) { return http(serverApiKey, ENDPOINT, timeout); }
    // Package-only seam for a local mock HTTP server. No public/custom URL configuration.
    static Transport http(String serverApiKey, URI endpoint) {
        return http(serverApiKey, endpoint, Duration.ofSeconds(10));
    }
    static Transport http(String serverApiKey, URI endpoint, Duration timeout) {
        if (serverApiKey == null || serverApiKey.isBlank()) throw new IllegalArgumentException("Server key required");
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
        return body -> {
            var request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("x-api-key", serverApiKey).header("Content-Type", "application/json")
                    .header("x-request-id", UUID.randomUUID().toString())
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var pending = client.sendAsync(request, info -> new LimitedBody());
            try {
                var response = pending.get(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
                String requestId = response.headers().firstValue("x-request-id").orElse("unavailable");
                if (!requestId.matches("[A-Za-z0-9._:-]{1,128}")) requestId = "unavailable";
                org.slf4j.LoggerFactory.getLogger(AiPlusFeedback.class).info("AI+ HTTP status={} requestId={}", response.statusCode(), requestId);
                return new Reply(response.statusCode(), response.body());
            } catch (java.util.concurrent.TimeoutException e) {
                pending.cancel(true); throw new HttpTimeoutException("AI request timed out");
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IOException("AI transport failed");
            } catch (InterruptedException e) {
                pending.cancel(true); throw e;
            }
        };
    }
    private static final class LimitedBody implements HttpResponse.BodySubscriber<String> {
        private final java.util.concurrent.CompletableFuture<String> result = new java.util.concurrent.CompletableFuture<>();
        private final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;
        public java.util.concurrent.CompletionStage<String> getBody() { return result; }
        public void onSubscribe(java.util.concurrent.Flow.Subscription value) {
            subscription = value; value.request(1);
        }
        public void onNext(List<java.nio.ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if (buffer.remaining() > 65536 - bytes.size()) {
                    subscription.cancel(); result.completeExceptionally(new IOException("AI response limit exceeded")); return;
                }
                byte[] part = new byte[buffer.remaining()]; buffer.get(part); bytes.writeBytes(part);
            }
            subscription.request(1);
        }
        public void onError(Throwable error) { result.completeExceptionally(error); }
        public void onComplete() { result.complete(bytes.toString(java.nio.charset.StandardCharsets.UTF_8)); }
    }
    public Result generate(String exerciseType, PilotPoseScorer.Result score, PublicationGate gate) {
        Consent consent = gate.current();
        if (!consent.active()) return empty(State.NO_CONSENT);
        var evidence = new TreeMap<String, PilotPoseScorer.Evidence>();
        var observed = score.sets().stream().flatMap(s -> s.evidence().stream()).toList();
        observed.stream().filter(e -> e.status() == NOT_MET)
                .sorted(Comparator.comparing(PilotPoseScorer.Evidence::score).thenComparing(PilotPoseScorer.Evidence::evidenceId))
                .limit(3).forEach(e -> evidence.put(e.evidenceId(), e));
        observed.stream().filter(e -> e.status() == MET).sorted(Comparator.comparing(PilotPoseScorer.Evidence::evidenceId))
                .limit(2).forEach(e -> evidence.put(e.evidenceId(), e));
        String body = request(exerciseType, score.rubricVersion(), evidence.values());
        // Pilot policy: no automatic retries. Persistent retry/lease policy awaits team agreement.
        Reply reply;
        try {
            Consent beforeSend = gate.current();
            if (!beforeSend.active() || beforeSend.generation() != consent.generation()) return empty(State.STALE_CONSENT);
            reply = transport.post(body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); return empty(State.EXTERNAL_FAILURE);
        } catch (IOException e) { return empty(State.EXTERNAL_FAILURE); }
        Result result;
        if (reply.status() != 200) result = empty(State.EXTERNAL_FAILURE);
        else {
            try { result = validate(reply.body(), evidence); }
            catch (RuntimeException e) { result = empty(State.INVALID_RESPONSE); }
        }
        Result accepted = gate.publishIfCurrent(consent.generation(), result) ? result : empty(State.STALE_CONSENT);
        org.slf4j.LoggerFactory.getLogger(AiPlusFeedback.class).info("AI+ model={} prompt={} state={}", model, PROMPT_VERSION, accepted.state());
        return accepted;
    }
    private String request(String type, String rubric, Collection<PilotPoseScorer.Evidence> evidence) {
        // Explicit allowlist: never serialize an account, record, raw frame or authentication object.
        var input = Map.of("exerciseType", type, "measurementType", type.equals("PLANK") ? "HOLD" : "REPETITIONS",
                "rubricVersion", rubric, "evidence", evidence.stream().map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("evidenceId", e.evidenceId()); m.put("setNumber", e.setNumber());
                    if (e.repetitionNumber() != null) m.put("repetitionNumber", e.repetitionNumber());
                    m.put("actionConstraint", AdvicePolicy.constraint(e));
                    m.put("sample", e.sample()); m.put("metric", e.metric()); m.put("status", e.status().name());
                    if (e.observedDeg() != null) m.put("observedDeg", e.observedDeg());
                    if (e.observedRangeDeg() != null) m.put("observedRangeDeg", e.observedRangeDeg());
                    return m;
                }).toList());
        return mapper.writeValueAsString(Map.of("model", model, "stream", false, "messages", List.of(
                Map.of("role", "system", "content", PROMPT), Map.of("role", "user", "content", mapper.writeValueAsString(input)))));
    }
    private Result validate(String body, Map<String, PilotPoseScorer.Evidence> evidence) {
        check(body != null && body.length() <= 65536);
        var envelope = mapper.readTree(body);
        var content = envelope.path("choices").path(0).path("message").path("content");
        check(content.isString() && content.asString().length() <= 12000);
        var root = mapper.readTree(content.asString()); exactKeys(root, "summary", "feedback");
        check(root.path("summary").isString() && root.path("summary").asString().length() <= 1000);
        var rows = root.path("feedback"); check(rows.isArray() && rows.size() <= 30);
        if (rows.isEmpty()) {
            check(evidence.isEmpty()); return new Result(State.INSUFFICIENT_EVIDENCE, "측정 근거가 부족해요.", List.of());
        }
        List<Feedback> safe = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (var row : rows) {
            exactKeys(row, "kind", "evidenceIds", "message");
            String kind = row.path("kind").asString();
            check(Set.of("STRENGTH", "IMPROVEMENT").contains(kind));
            check(row.path("message").isString() && !row.path("message").asString().isBlank() && row.path("message").asString().length() <= 1000);
            var ids = row.path("evidenceIds"); check(ids.isArray() && !ids.isEmpty() && ids.size() <= 10);
            // One observation per action avoids a sentence being applied to a different body part.
            if (ids.size() != 1 || !ids.path(0).isString()) continue;
            var e = evidence.get(ids.path(0).asString());
            String advice = row.path("message").asString();
            if (e == null || !(kind.equals("STRENGTH") ? e.status() == MET : e.status() == NOT_MET)
                    || !AdvicePolicy.accepts(advice, e)) continue;
            if (used.add(e.evidenceId())) safe.add(new Feedback(kind, List.of(e.evidenceId()), factual(e) + " " + advice));
        }
        check(!safe.isEmpty());
        return new Result(State.READY, "측정된 관측값의 서버 판정을 확인해 주세요.", List.copyOf(safe));
    }
    private String factual(PilotPoseScorer.Evidence e) {
        String scope = e.setNumber() + "세트" + (e.repetitionNumber() == null ? " 측정된 유효 구간" : " " + e.repetitionNumber() + "회차 " + (e.sample().equals("end") ? "종료 자세" : "최저점"));
        String value = e.observedRangeDeg() == null ? e.observedDeg() + "°"
                : e.observedRangeDeg().min() + "~" + e.observedRangeDeg().max() + "°";
        String label = switch (e.metric()) {
            case "KNEE", "LEFT_KNEE", "RIGHT_KNEE", "FRONT_KNEE" -> "무릎 각도";
            case "HIP" -> "고관절 각도";
            case "ELBOW" -> "팔꿈치 각도";
            case "BODY_ALIGNMENT" -> "몸통 정렬 각도";
            case "TRUNK_INCLINATION" -> "상체 기울기";
            case "TRUNK_MINUS_SHANK" -> "상체와 정강이 기울기 차이";
            default -> throw new IllegalArgumentException("Unknown scored metric");
        };
        return scope + " " + label + " " + value + ": " + (e.status() == MET ? "시험용 목표 범위 충족" : "시험용 목표 범위 미달") + ".";
    }
    private static void exactKeys(JsonNode node, String... names) {
        check(node.isObject() && node.size() == names.length);
        var allowed = Set.of(names); for (var e : node.properties()) check(allowed.contains(e.getKey()));
    }
    private static void check(boolean condition) { if (!condition) throw new IllegalArgumentException("Invalid AI response"); }
    private static Result empty(State state) { return new Result(state, "", List.of()); }
    private static final String PROMPT;
    static {
        try (var stream = AiPlusFeedback.class.getResourceAsStream("/posefeedback/pose-ko-2.txt")) {
            PROMPT = new String(Objects.requireNonNull(stream).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) { throw new IllegalStateException("AI prompt resource missing"); }
    }
}
