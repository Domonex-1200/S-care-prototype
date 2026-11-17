package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.util.*;

/** GPT selects evidence and composes bounded advice. Observation sentences come from stored measurements. */
public final class MemberGptFeedback {
    public static final String PROMPT_VERSION = "member-pose-ko-1";
    public record Fact(String evidenceId, int setNumber, Integer repetitionNumber, String metric,
                       Double observedDeg, PoseMeasurements.Range observedRangeDeg, List<String> allowedMessages) {}
    private final AiPlusFeedback.Transport transport;
    private final String model;
    private final JsonMapper mapper = JsonMapper.builder()
            .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    public MemberGptFeedback(AiPlusFeedback.Transport transport, String model) {
        if (!TigrisSettings.GPT_MODELS.contains(model)) throw new IllegalArgumentException("Unsupported GPT model");
        this.transport = transport; this.model = model;
    }
    public AiPlusFeedback.Result generate(ExerciseRecordCreateRequest request) {
        var facts = facts(request);
        if (facts.isEmpty()) return empty(AiPlusFeedback.State.INSUFFICIENT_EVIDENCE);
        var input = Map.of("exerciseType", request.exerciseType().name(), "evidence", facts);
        String payload = mapper.writeValueAsString(Map.of("model", model, "stream", false, "messages", List.of(
                Map.of("role", "system", "content", PROMPT), Map.of("role", "user", "content", mapper.writeValueAsString(input)))));
        try {
            var reply = transport.post(payload);
            if (reply.status() == 401 || reply.status() == 403) return empty(AiPlusFeedback.State.CONFIGURATION_ERROR);
            if (reply.status() == 429 || reply.status() >= 500) return empty(AiPlusFeedback.State.EXTERNAL_FAILURE);
            if (reply.status() != 200) return empty(AiPlusFeedback.State.INVALID_RESPONSE);
            return validate(reply.body(), facts);
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); return empty(AiPlusFeedback.State.EXTERNAL_FAILURE); }
        catch (IOException e) { return empty(AiPlusFeedback.State.EXTERNAL_FAILURE); }
        catch (RuntimeException e) { return empty(AiPlusFeedback.State.INVALID_RESPONSE); }
    }
    static List<Fact> facts(ExerciseRecordCreateRequest request) {
        if (request.poseMeasurements() == null) return List.of();
        var measurements = PoseMeasurements.parse(request.poseMeasurements().toString(), request.exerciseType());
        var selected = new LinkedHashSet<Integer>();
        if (measurements.sets().isEmpty()) return List.of();
        selected.add(0); selected.add(measurements.sets().size() / 2); selected.add(measurements.sets().size() - 1);
        var facts = new ArrayList<Fact>();
        for (int index : selected) {
            var set = measurements.sets().get(index);
            if (set.acceptedHoldMs() != null) {
                if (set.measuredFrames() < 2 || set.acceptedHoldMs() <= 0) continue;
                for (var e : new TreeMap<>(set.ranges()).entrySet()) add(facts, set.number(), null, e.getKey(), null, e.getValue());
            } else {
                var complete = set.repetitions().stream().filter(r -> !r.incomplete() && !r.lowest().isEmpty()).toList();
                if (complete.isEmpty()) continue;
                var rep = complete.get(complete.size() / 2);
                for (var e : new TreeMap<>(rep.lowest()).entrySet()) add(facts, set.number(), rep.number(), e.getKey(), e.getValue(), null);
            }
        }
        return List.copyOf(facts.subList(0, Math.min(9, facts.size())));
    }
    private static void add(List<Fact> facts, int set, Integer rep, String metric, Double value, PoseMeasurements.Range range) {
        String action = switch (metric) {
            case "KNEE", "LEFT_KNEE", "RIGHT_KNEE" -> range == null ? "무릎과 발끝의 방향을 맞추며 천천히 움직여" : "무릎을 무리하지 않는 범위에서 편안하게 펴";
            case "HIP" -> "고관절을 무리하지 않는 범위에서 천천히 움직여";
            case "ELBOW" -> range == null ? "팔꿈치를 천천히 굽혔다 펴며 움직여" : "팔꿈치로 바닥을 안정적으로 지지해";
            case "BODY_ALIGNMENT" -> "어깨부터 발목까지 몸을 일직선에 가깝게 유지해";
            case "TRUNK_INCLINATION" -> "상체가 흔들리지 않도록 천천히 움직여";
            default -> null;
        };
        if (action == null) return;
        String id = "s" + set + (rep == null ? "-range-" : "-r" + rep + "-lowest-") + metric;
        facts.add(new Fact(id, set, rep, metric, value, range, List.of(
                "다음에는 " + action + " 보세요.", "다음에는 " + action + " 주세요.",
                "편안한 범위에서 " + action + " 보세요.", "편안한 범위에서 " + action + " 주세요.")));
    }
    private AiPlusFeedback.Result validate(String body, List<Fact> facts) {
        if (body == null || body.length() > 65536) throw new IllegalArgumentException();
        var envelope = mapper.readTree(body);
        if (envelope.hasNonNull("error")) return empty(AiPlusFeedback.State.EXTERNAL_FAILURE);
        var content = envelope.path("choices").path(0).path("message").path("content");
        if (!content.isString() || content.asString().length() > 12000) throw new IllegalArgumentException();
        String text = content.asString().strip();
        if (text.startsWith("```json\n") && text.endsWith("```")) text = text.substring(8, text.length()-3).strip();
        var root = mapper.readTree(text);
        if (!root.isObject() || root.size() != 1 || !root.path("feedback").isArray() || root.path("feedback").size() > 5) throw new IllegalArgumentException();
        var byId = new HashMap<String, Fact>(); facts.forEach(f -> byId.put(f.evidenceId(), f));
        var used = new HashSet<String>(); var accepted = new ArrayList<AiPlusFeedback.Feedback>();
        for (var row : root.path("feedback")) {
            if (!row.isObject() || row.size()!=3 || !"COACHING".equals(row.path("kind").asString())) continue;
            var ids = row.path("evidenceIds");
            if (!ids.isArray() || ids.size()!=1 || !ids.path(0).isString() || !row.path("message").isString()) continue;
            var fact = byId.get(ids.path(0).asString());
            String message = row.path("message").asString();
            if (fact == null || !fact.allowedMessages().contains(message) || !used.add(fact.evidenceId())) continue;
            accepted.add(new AiPlusFeedback.Feedback("COACHING", List.of(fact.evidenceId()), observation(fact) + " " + message));
        }
        if (accepted.isEmpty()) return empty(AiPlusFeedback.State.INVALID_RESPONSE);
        return new AiPlusFeedback.Result(AiPlusFeedback.State.READY,
                "선택한 측정값에 대한 운동 팁이에요. 측정되지 않은 구간의 자세까지 평가한 것은 아니에요.", List.copyOf(accepted));
    }
    private static String observation(Fact f) {
        String label = switch (f.metric()) {
            case "KNEE", "LEFT_KNEE", "RIGHT_KNEE" -> "무릎 각도";
            case "HIP" -> "고관절 각도";
            case "ELBOW" -> "팔꿈치 각도";
            case "BODY_ALIGNMENT" -> "몸통 정렬 각도";
            case "TRUNK_INCLINATION" -> "상체 기울기";
            default -> throw new IllegalArgumentException();
        };
        return f.setNumber()+"세트 "+(f.repetitionNumber()==null ? "유효 측정 구간 " : f.repetitionNumber()+"회차 최저점 ")+label+" "
                +(f.observedRangeDeg()==null ? f.observedDeg()+"°" : f.observedRangeDeg().min()+"~"+f.observedRangeDeg().max()+"°")+".";
    }
    private static AiPlusFeedback.Result empty(AiPlusFeedback.State state) { return new AiPlusFeedback.Result(state, "", List.of()); }
    private static final String PROMPT = """
        당신은 홈트레이닝 운동 팁을 한국어로 안내합니다. 입력은 선택한 관절 측정값이며 전체 운동의 정확도를 증명하지 않습니다.
        점수, 정상/비정상 판정, 의학적 진단, 치료, 측정되지 않은 자세에 대한 사실을 만들지 마세요.
        입력 evidence 중 도움이 될 관측을 최대 3개 고르세요. 각 관측의 allowedMessages에서 문장 하나를 그대로 선택하세요.
        반드시 다음 형태의 JSON 객체 하나만 출력하세요. 마크다운이나 추가 필드는 금지합니다.
        {"feedback":[{"kind":"COACHING","evidenceIds":["입력 evidenceId"],"message":"해당 관측의 allowedMessages 중 한 문장"}]}
        서로 다른 evidenceId를 선택하세요. 숫자 관측 문장과 점수는 서버가 별도로 처리하므로 출력하지 마세요.
        """;
}
