package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.util.*;

/** GPT chooses the most useful exercise-specific cues grounded in the measurements. */
public final class MemberGptFeedback {
    public static final String PROMPT_VERSION = "member-pose-ko-9";
    public record Segment(int setNumber, int checked, int outside) {}
    public record Support(int checked, int outside, int setsWithIssue, double averageScoreLoss,
                          Segment first, Segment last) {}
    public record Fact(String evidenceId, int setNumber, Integer repetitionNumber, String metric, String sample,
                       String kind, Double observedDeg, PoseMeasurements.Range observedRangeDeg,
                       List<String> allowedMessages, Support support) {}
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
        String exercise = request.exerciseType().name();
        var input = Map.of("exerciseType", exercise, "evidence", facts);
        String payload = mapper.writeValueAsString(Map.of("model", model, "stream", false, "messages", List.of(
                Map.of("role", "system", "content", PROMPT), Map.of("role", "user", "content", mapper.writeValueAsString(input)))));
        try {
            var reply = transport.post(payload);
            if (reply.status() == 401 || reply.status() == 403) return empty(AiPlusFeedback.State.CONFIGURATION_ERROR);
            if (reply.status() == 429 || reply.status() >= 500) return empty(AiPlusFeedback.State.EXTERNAL_FAILURE);
            if (reply.status() != 200) return empty(AiPlusFeedback.State.INVALID_RESPONSE);
            return validate(reply.body(), facts, exercise);
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); return empty(AiPlusFeedback.State.EXTERNAL_FAILURE); }
        catch (IOException e) { return empty(AiPlusFeedback.State.EXTERNAL_FAILURE); }
        catch (RuntimeException e) { return empty(AiPlusFeedback.State.INVALID_RESPONSE); }
    }
    static List<Fact> facts(ExerciseRecordCreateRequest request) {
        var analysis = ReferencePoseAnalysis.evaluate(request);
        if (analysis == null) return List.of();
        var byCriterion = new LinkedHashMap<String, List<PilotPoseScorer.Evidence>>();
        for (var set : analysis.sets()) {
            if (set.score() == null && (set.cameraViews().isEmpty() || set.acceptedHoldMs() != null)) continue;
            var evaluated = Set.copyOf(set.evaluatedRepetitionNumbers());
            for (var evidence : set.evidence()) {
                if (evidence.status() == PilotPoseScorer.Status.NOT_EVALUABLE
                        || evidence.repetitionNumber() != null && !evaluated.contains(evidence.repetitionNumber())) continue;
                byCriterion.computeIfAbsent(evidence.sample() + "/" + evidence.metric(), ignored -> new ArrayList<>())
                        .add(evidence);
            }
        }
        var strengths = new ArrayList<Fact>();
        var actions = new ArrayList<Fact>();
        var groups = byCriterion.values().stream().sorted(Comparator
                .comparingDouble(MemberGptFeedback::totalScoreLoss)
                .thenComparingDouble(MemberGptFeedback::averageScoreLoss).reversed()).toList();
        boolean hasImprovement = groups.stream().flatMap(List::stream)
                .anyMatch(row -> row.status() == PilotPoseScorer.Status.NOT_MET);
        String exercise = request.exerciseType().name();
        for (var rows : groups) {
            var met = rows.stream().filter(e -> e.status() == PilotPoseScorer.Status.MET).toList();
            var flagged = rows.stream().filter(e -> e.status() == PilotPoseScorer.Status.NOT_MET)
                    .min(Comparator.comparingDouble(PilotPoseScorer.Evidence::score)
                            .thenComparing(Comparator.comparingInt(PilotPoseScorer.Evidence::setNumber).reversed())).orElse(null);
            var support = support(rows);
            if (met.size() > rows.size() - met.size()) {
                var example = met.getFirst();
                var label = CoachCues.label(exercise, example.metric(), example.sample());
                var text = example.repetitionNumber() == null
                        ? label + " 기준에 맞는 세트가 있었어요."
                        : label + " 기준을 " + (met.size() == rows.size()
                                ? "평가한 " + rows.size() + "회 모두 지켰어요."
                                : "평가한 " + rows.size() + "회 중 " + met.size() + "회 지켰어요.");
                strengths.add(fact(example, "STRENGTH", List.of(text), support));
            }
            var focus = flagged != null ? flagged : !hasImprovement && !met.isEmpty() ? met.getFirst() : null;
            if (focus != null) {
                var cues = CoachCues.forMeasurement(exercise, focus.metric(), focus.sample(), focus.observedDeg());
                if (!cues.isEmpty()) actions.add(fact(focus, "NEXT_ACTION", cues, support));
            }
        }
        var focus = hasImprovement && !actions.isEmpty() ? actions.getFirst() : null;
        var rankedStrengths = strengths.stream().sorted(Comparator
                .comparingInt((Fact fact) -> focus != null && sameCriterion(fact, focus) ? 1 : 0)
                .thenComparing(Comparator.comparingInt(
                        (Fact fact) -> fact.support().checked() - fact.support().outside()).reversed())
                .thenComparingInt(fact -> fact.support().outside()));
        return java.util.stream.Stream.concat(rankedStrengths.limit(4), actions.stream().limit(hasImprovement ? 1 : 4)).toList();
    }

    private static boolean sameCriterion(Fact first, Fact second) {
        return first.metric().equals(second.metric()) && first.sample().equals(second.sample());
    }

    private static double totalScoreLoss(List<PilotPoseScorer.Evidence> rows) {
        return rows.stream().mapToDouble(row -> (100.0 - row.score()) * row.weight()).sum();
    }

    private static double averageScoreLoss(List<PilotPoseScorer.Evidence> rows) {
        return totalScoreLoss(rows) / rows.size();
    }

    private static Support support(List<PilotPoseScorer.Evidence> rows) {
        var bySet = new TreeMap<Integer, List<PilotPoseScorer.Evidence>>();
        int outside = 0;
        for (var row : rows) {
            bySet.computeIfAbsent(row.setNumber(), ignored -> new ArrayList<>()).add(row);
            if (row.status() == PilotPoseScorer.Status.NOT_MET) outside++;
        }
        var segments = bySet.entrySet().stream().map(entry -> new Segment(entry.getKey(), entry.getValue().size(),
                (int) entry.getValue().stream().filter(row -> row.status() == PilotPoseScorer.Status.NOT_MET).count())).toList();
        int affected = (int) segments.stream().filter(segment -> segment.outside() > 0).count();
        return new Support(rows.size(), outside, affected, averageScoreLoss(rows), segments.getFirst(), segments.getLast());
    }

    private static Fact fact(PilotPoseScorer.Evidence row, String kind, List<String> messages, Support support) {
        return new Fact(row.evidenceId(), row.setNumber(), row.repetitionNumber(), row.metric(), row.sample(),
                kind, row.observedDeg(), row.observedRangeDeg(), messages, support);
    }
    private AiPlusFeedback.Result validate(String body, List<Fact> facts, String exercise) {
        if (body == null || body.length() > 65536) throw new IllegalArgumentException();
        var envelope = mapper.readTree(body);
        if (envelope.hasNonNull("error")) return empty(AiPlusFeedback.State.EXTERNAL_FAILURE);
        var content = envelope.path("choices").path(0).path("message").path("content");
        if (!content.isString() || content.asString().length() > 12000) throw new IllegalArgumentException();
        String text = content.asString().strip();
        if (text.startsWith("```json\n") && text.endsWith("```")) text = text.substring(8, text.length()-3).strip();
        var root = mapper.readTree(text);
        if (!root.isObject() || root.size() != 1 || !root.path("feedback").isArray() || root.path("feedback").size() > 5) throw new IllegalArgumentException();
        var byId = new HashMap<String, Fact>(); facts.forEach(f -> byId.put(f.kind() + "/" + f.evidenceId(), f));
        var used = new HashSet<String>();
        var accepted = new ArrayList<AiPlusFeedback.Feedback>();
        for (var row : root.path("feedback")) {
            if (!row.isObject() || row.size() != 3 || !row.path("kind").isString()) continue;
            String kind = row.path("kind").asString();
            var ids = row.path("evidenceIds");
            if (!ids.isArray() || ids.size()!=1 || !ids.path(0).isString() || !row.path("message").isString()) continue;
            var fact = byId.get(kind + "/" + ids.path(0).asString());
            String message = row.path("message").asString();
            if (fact == null || !fact.allowedMessages().contains(message)
                    || !used.add(kind)) continue;
            appendFeedback(accepted, fact, message, exercise);
            if (used.size() == 2) break;
        }
        if (accepted.isEmpty()) return empty(AiPlusFeedback.State.INVALID_RESPONSE);
        for (var fact : facts) {
            if (used.add(fact.kind())) appendFeedback(accepted, fact, fact.allowedMessages().getFirst(), exercise);
        }
        return new AiPlusFeedback.Result(AiPlusFeedback.State.READY,
                used.contains("NEXT_ACTION") ? "다음 운동에서는 한 가지에 집중해 보세요."
                        : "이번 동작을 다음에도 이어가 보세요.", List.copyOf(accepted));
    }
    private static void appendFeedback(List<AiPlusFeedback.Feedback> output, Fact fact, String message, String exercise) {
        var evidenceIds = List.of(fact.evidenceId());
        var support = fact.support();
        if (fact.kind().equals("NEXT_ACTION") && support.outside() > 0) {
            String label = CoachCues.label(exercise, fact.metric(), fact.sample());
            String reason;
            var first = support.first();
            var last = support.last();
            if (fact.repetitionNumber() == null) {
                reason = label + " · 평가한 " + support.checked() + "세트 중 " + support.outside()
                        + "세트에서 관측된 각도 범위 전체가 참고 범위를 벗어났어요.";
            } else if (support.outside() == 1) {
                var at = fact.setNumber() + "세트" + (fact.repetitionNumber() == null ? "" : " " + fact.repetitionNumber() + "회");
                reason = at + "에서 " + label + " 항목이 참고 범위를 벗어났어요.";
            } else {
                reason = label + " · 평가한 " + support.checked() + "회 중 " + support.outside() + "회가 참고 범위를 벗어났어요.";
                if (first.setNumber() != last.setNumber() && first.checked() >= 2 && last.checked() >= 2
                        && last.outside() * first.checked() > first.outside() * last.checked()) {
                    reason += " " + last.setNumber() + "세트에서 이 비율이 더 높았어요.";
                }
            }
            output.add(new AiPlusFeedback.Feedback("IMPROVEMENT", evidenceIds, reason));
        }
        output.add(new AiPlusFeedback.Feedback(fact.kind(), evidenceIds, message));
    }
    private static AiPlusFeedback.Result empty(AiPlusFeedback.State state) { return new AiPlusFeedback.Result(state, "", List.of()); }
    private static final String PROMPT;
    static {
        try (var stream = MemberGptFeedback.class.getResourceAsStream("/posefeedback/" + PROMPT_VERSION + ".txt")) {
            PROMPT = new String(Objects.requireNonNull(stream).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) { throw new IllegalStateException("Member coaching prompt missing", e); }
    }
}
