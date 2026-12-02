package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.*;

class PoseFeedbackTests {
    private final PilotPoseScorer scorer = new PilotPoseScorer();
    private final JsonMapper mapper = JsonMapper.builder().build();
    private String fixture(ExerciseType type) throws IOException {
        try (var s = getClass().getResourceAsStream("/posefeedback/" + type.name().toLowerCase() + ".json")) {
            return new String(Objects.requireNonNull(s).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    private ExerciseSessionDetails details(boolean hold, int count, long time, long target) {
        return new ExerciseSessionDetails(1, new Goal(1, hold ? null : count, hold ? target : null),
                List.of(new SetResult(1, SetStatus.COMPLETED, hold ? null : count, hold ? time : null)), EndReason.GOAL_COMPLETED);
    }
    private PilotPoseScorer.Result score(String json, ExerciseType type, int accepted) {
        return scorer.evaluate(PoseMeasurements.parse(json, type), details(type == ExerciseType.PLANK, accepted, 12000, 12000));
    }
    @Test void allSportsNormalAndDeterministic() throws Exception {
        for (var type : ExerciseType.values()) {
            var a = score(fixture(type), type, 1);
            assertEquals(100, a.score(), type.name());
            assertEquals(a, score(fixture(type), type, 1));
            assertEquals("UNAPPROVED_PILOT", a.approval());
        }
    }
    @Test void boundaryAndMissingPerSport() throws Exception {
        assertEquals(92, score(fixture(ExerciseType.SQUAT).replace("90,", "105,"), ExerciseType.SQUAT, 1).score());
        assertNull(score(fixture(ExerciseType.SQUAT).replace("\"KNEE\": 90", "\"KNEE\": null"), ExerciseType.SQUAT, 1).score());
        assertEquals(98, score(fixture(ExerciseType.LUNGE).replace("85,", "64,"), ExerciseType.LUNGE, 1).score());
        assertNull(score(fixture(ExerciseType.LUNGE).replace("\"LEFT\"", "null"), ExerciseType.LUNGE, 1).score());
        assertEquals(93, score(fixture(ExerciseType.PUSH_UP).replace("90,", "105,"), ExerciseType.PUSH_UP, 1).score());
        assertNull(score(fixture(ExerciseType.PUSH_UP).replace("\"ELBOW\": 90", "\"ELBOW\": null"), ExerciseType.PUSH_UP, 1).score());
        assertNull(score(fixture(ExerciseType.PLANK).replace("171,", "168,"), ExerciseType.PLANK, 1).score());
        var missingRange = mapper.readTree(fixture(ExerciseType.PLANK));
        ((tools.jackson.databind.node.ObjectNode) missingRange.path("sets").path(0).path("angleRangesDeg")).remove("BODY_ALIGNMENT");
        assertNull(score(mapper.writeValueAsString(missingRange), ExerciseType.PLANK, 1).score());
    }
    @Test void shallowerAcceptedLungeStillLowersReferenceScore() throws Exception {
        String lunge = fixture(ExerciseType.LUNGE);
        assertEquals(78, score(lunge.replace("85,", "112,"), ExerciseType.LUNGE, 1).score());
        assertEquals(74, score(lunge.replace("85,", "114,"), ExerciseType.LUNGE, 1).score());
    }

    @Test void pushUpElbowFlexionAloneDoesNotClaimExcessiveDepth() throws Exception {
        var fixture = fixture(ExerciseType.PUSH_UP);
        var deep = score(fixture.replace("90,", "58.5,").replace("170", "153.7"), ExerciseType.PUSH_UP, 1);
        assertEquals(100, deep.score());
        assertEquals("pilot-2", deep.rubricVersion());
        assertTrue(deep.sets().getFirst().evidence().stream().allMatch(row -> row.status() == PilotPoseScorer.Status.MET));
        assertEquals(88, score(fixture.replace("170", "132"), ExerciseType.PUSH_UP, 1).score());
        assertTrue(score(fixture.replace("174", "155"), ExerciseType.PUSH_UP, 1).score() < 100);
    }

    @Test void plankScoresOnlySupportedRangesAndKeepsMixedMeasurementsUnrated() throws Exception {
        var fixture = fixture(ExerciseType.PLANK);
        var mixed = score(fixture.replace("167,", "146,"), ExerciseType.PLANK, 1);
        assertEquals(100, mixed.score()); // Body and elbow account for 80% of the rubric.
        assertEquals(PilotPoseScorer.Status.NOT_EVALUABLE, mixed.sets().getFirst().evidence().getLast().status());
        assertEquals(146, mixed.sets().getFirst().evidence().getLast().observedRangeDeg().min());
        var low = score(fixture.replace("171,", "151,").replace("178", "163"), ExerciseType.PLANK, 1);
        assertEquals(88, low.score());
        assertEquals(PilotPoseScorer.Status.NOT_MET, low.sets().getFirst().evidence().getFirst().status());
        assertNull(score(fixture.replace("171,", "151,"), ExerciseType.PLANK, 1).score());
    }

    private String repetitions(int rows, int incomplete) throws Exception {
        var root = mapper.readTree(fixture(ExerciseType.SQUAT));
        var set = (tools.jackson.databind.node.ObjectNode) root.path("sets").path(0);
        var original = set.path("repetitions").path(0);
        var array = mapper.createArrayNode();
        for (int i = 1; i <= rows; i++) {
            var row = (tools.jackson.databind.node.ObjectNode) original.deepCopy();
            row.put("repetitionNumber", i); row.put("incomplete", i <= incomplete); array.add(row);
        }
        set.set("repetitions", array); return mapper.writeValueAsString(root);
    }
    @Test void coverageUsesAcceptedCountAndIncomplete() throws Exception {
        assertNull(score(repetitions(6, 0), ExerciseType.SQUAT, 10).score());
        var result = score(repetitions(7, 0), ExerciseType.SQUAT, 10);
        assertEquals(100, result.score()); assertEquals(7, result.sets().getFirst().evaluatedRepetitions());
        assertNull(score(repetitions(7, 1), ExerciseType.SQUAT, 10).score());
        assertThrows(IllegalArgumentException.class, () -> score(repetitions(11, 0), ExerciseType.SQUAT, 10));
        assertNull(score(repetitions(1, 1), ExerciseType.SQUAT, 1).score());
    }
    @Test void signedDifferenceAndObservableWeight() throws Exception {
        String json = fixture(ExerciseType.SQUAT).replace("28,", "0,").replace("20", "40");
        assertEquals(100, score(json, ExerciseType.SQUAT, 1).score()); // signed -40, not abs(40)
        assertEquals(100, score(json.replace("\"HIP\": 95", "\"HIP\": null"), ExerciseType.SQUAT, 1).score());
        assertNull(score(json.replace("\"HIP\": 95", "\"HIP\": null").replace("\"SHANK_INCLINATION\": 40", "\"SHANK_INCLINATION\": null"), ExerciseType.SQUAT, 1).score());
    }
    @Test void plankFrameBoundaryAndShortGoal() throws Exception {
        for (int frames : List.of(14, 15)) {
            var input = PoseMeasurements.parse(fixture(ExerciseType.PLANK).replace("12000", "3000").replace("180,", frames + ","), ExerciseType.PLANK);
            assertEquals(frames == 14 ? null : 100, scorer.evaluate(input, details(true, 0, 3000, 3000)).score());
        }
        assertEquals(100, scorer.evaluate(PoseMeasurements.parse(fixture(ExerciseType.PLANK).replace("12000", "4999"), ExerciseType.PLANK),
                details(true, 0, 4999, 4000)).score());
    }
    @Test void rejectInvalidShapesRangesVersionsAndUnits() throws Exception {
        var valid = fixture(ExerciseType.SQUAT);
        for (String bad : List.of(valid.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"),
                valid.replace("90,", "181,"), valid.replace("90,", "-1,"), valid.replace("90,", "\"90deg\","),
                valid.replace("REPETITIONS", "HOLD"), valid.replace("\"LEFT\"", "\"FRONT\""),
                valid.replace("\"KNEE\": 90", "\"KNEE\": 90, \"KNEE\": 91"),
                valid.replace("\"KNEE\": 90", "\"COORDINATES\": 90")))
            assertThrows(IllegalArgumentException.class, () -> PoseMeasurements.parse(bad, ExerciseType.SQUAT));
        assertThrows(IllegalArgumentException.class, () -> PoseMeasurements.parse(valid, ExerciseType.LUNGE));
        assertThrows(IllegalArgumentException.class, () -> PoseMeasurements.parse(" ".repeat(262145), ExerciseType.SQUAT));
        assertThrows(IllegalArgumentException.class, () -> PoseMeasurements.parse(fixture(ExerciseType.PLANK).replace("\"min\": 86", "\"min\": 100"), ExerciseType.PLANK));
    }
    @Test void overallCoverageWeightsRepetitionsAndRoundsOnlyAtEnd() throws Exception {
        var first = PoseMeasurements.parse(fixture(ExerciseType.SQUAT), ExerciseType.SQUAT).sets().getFirst();
        var lower = PoseMeasurements.parse(repetitions(3, 0).replace("\"KNEE\":90", "\"KNEE\":120"), ExerciseType.SQUAT).sets().getFirst();
        var second = new PoseMeasurements.SetMeasurement(2, lower.repetitions(), null, null, Map.of());
        var input = new PoseMeasurements(ExerciseType.SQUAT, List.of(first, second));
        var details = new ExerciseSessionDetails(1, new Goal(2, 1, null), List.of(
                new SetResult(1, SetStatus.COMPLETED, 1, null), new SetResult(2, SetStatus.COMPLETED, 3, null)), EndReason.GOAL_COMPLETED);
        var result = scorer.evaluate(input, details);
        assertEquals(75, result.score());
        assertEquals(200.0 / 3, result.sets().get(1).score(), 1e-9);
        var threeSets = new ExerciseSessionDetails(1, new Goal(3, 1, null), List.of(
                new SetResult(1, SetStatus.COMPLETED, 1, null), new SetResult(2, SetStatus.COMPLETED, 3, null),
                new SetResult(3, SetStatus.COMPLETED, 1, null)), EndReason.GOAL_COMPLETED);
        assertNull(scorer.evaluate(input, threeSets).score());
        var partial = new ExerciseSessionDetails(1, new Goal(2, 1, null), List.of(new SetResult(1, SetStatus.COMPLETED, 1, null)), EndReason.PARTIAL_RECORD_SAVED);
        assertThrows(IllegalArgumentException.class, () -> scorer.evaluate(input, partial));
    }
    @Test void validEmptyAiResultIsDifferentFromExternalFailure() throws Exception {
        var score = score(fixture(ExerciseType.PUSH_UP).replace("90,", "null,").replace("174", "null").replace("170", "null"), ExerciseType.PUSH_UP, 1);
        var body = mapper.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", "{\"summary\":\"근거 부족\",\"feedback\":[]}")))));
        var adapter = new AiPlusFeedback(request -> new AiPlusFeedback.Reply(200, body), "m");
        assertEquals(AiPlusFeedback.State.INSUFFICIENT_EVIDENCE, adapter.generate("PUSH_UP", score, new Gate()).state());
        assertEquals(AiPlusFeedback.State.EXTERNAL_FAILURE, new AiPlusFeedback(request -> new AiPlusFeedback.Reply(503, ""), "m").generate("PUSH_UP", score, new Gate()).state());
    }
    private static class Gate implements AiPlusFeedback.PublicationGate {
        boolean active = true; long generation = 1; AiPlusFeedback.Result published;
        public AiPlusFeedback.Consent current() { return new AiPlusFeedback.Consent(active, generation); }
        public boolean publishIfCurrent(long g, AiPlusFeedback.Result r) {
            if (!active || g != generation) return false; published = r; return true;
        }
    }
    private String reply(String kind, String id, String message) {
        return mapper.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content",
                mapper.writeValueAsString(Map.of("summary", "허위 요약: 999회", "feedback", List.of(Map.of(
                        "kind", kind, "evidenceIds", List.of(id), "message", message)))))))));
    }
    @Test void aiRequestAllowlistAndFactualAssembly() throws Exception {
        var result = score(fixture(ExerciseType.PUSH_UP), ExerciseType.PUSH_UP, 1);
        var id = result.sets().getFirst().evidence().getFirst().evidenceId();
        var adapter = new AiPlusFeedback(body -> {
            var root = mapper.readTree(body); assertFalse(root.path("stream").asBoolean());
            assertEquals("server-model", root.path("model").asString());
            assertFalse(body.contains("recordId")); assertFalse(body.contains("ownerId")); assertFalse(body.contains("score"));
            assertFalse(body.contains("token")); assertFalse(body.contains("coordinates"));
            return new AiPlusFeedback.Reply(200, reply("STRENGTH", id, "999회에서 허리 각도가 4도였다"));
        }, "server-model");
        var response = adapter.generate("PUSH_UP", result, new Gate());
        assertEquals(AiPlusFeedback.State.INVALID_RESPONSE, response.state());
        assertFalse(response.toString().contains("999"));
    }
    @Test void consentRevocationReconsentDeletionAndFailures() throws Exception {
        var result = score(fixture(ExerciseType.SQUAT), ExerciseType.SQUAT, 1);
        var id = result.sets().getFirst().evidence().getFirst().evidenceId();
        Gate denied = new Gate(); denied.active = false;
        assertEquals(AiPlusFeedback.State.NO_CONSENT, new AiPlusFeedback(body -> { fail("No call without consent"); return null; }, "m").generate("SQUAT", result, denied).state());
        for (boolean reconsent : List.of(false, true)) {
            Gate gate = new Gate();
            var adapter = new AiPlusFeedback(body -> {
                gate.active = reconsent; gate.generation += 2;
                return new AiPlusFeedback.Reply(200, reply("STRENGTH", id, "정상"));
            }, "m");
            assertEquals(AiPlusFeedback.State.STALE_CONSENT, adapter.generate("SQUAT", result, gate).state());
            assertNull(gate.published);
        }
        var calls = new AtomicInteger();
        assertEquals(AiPlusFeedback.State.EXTERNAL_FAILURE, new AiPlusFeedback(body -> { calls.incrementAndGet(); throw new java.net.http.HttpTimeoutException("test"); }, "m").generate("SQUAT", result, new Gate()).state());
        assertEquals(1, calls.get());
        for (var body : List.of("invalid", reply("STRENGTH", "invented", "abc"), reply("IMPROVEMENT", id, "abc"),
                mapper.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", "{\"summary\":\"不足\",\"feedback\":[]}")))))))
            assertEquals(AiPlusFeedback.State.INVALID_RESPONSE, new AiPlusFeedback(request -> new AiPlusFeedback.Reply(200, body), "m").generate("SQUAT", result, new Gate()).state());
        assertEquals(result, score(fixture(ExerciseType.SQUAT), ExerciseType.SQUAT, 1));
    }
}
