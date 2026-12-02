package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Schema-1 measurement reader shared by the optional record POST field and pilot scorer. */
public record PoseMeasurements(ExerciseType exerciseType, List<SetMeasurement> sets, boolean viewAware) {
    public PoseMeasurements(ExerciseType exerciseType, List<SetMeasurement> sets) { this(exerciseType, sets, false); }
    public enum CameraView { FRONT, SIDE, OBLIQUE, UNCONFIRMED, MIXED }
    public record Range(double min, double max) {}
    public record Repetition(int number, String side, boolean incomplete,
                             Map<String, Double> start, Map<String, Double> lowest, Map<String, Double> end,
                             CameraView cameraView) {}
    public record SetMeasurement(int number, List<Repetition> repetitions, Long acceptedHoldMs,
                                 Integer measuredFrames, Map<String, Range> ranges, CameraView cameraView) {
        public SetMeasurement(int number, List<Repetition> repetitions, Long acceptedHoldMs,
                              Integer measuredFrames, Map<String, Range> ranges) {
            this(number, repetitions, acceptedHoldMs, measuredFrames, ranges, null);
        }
    }
    private static final Set<String> FRONT_SQUAT_METRICS = Set.of("FRONT_KNEE_INWARD", "FRONT_KNEE_DIFFERENCE");
    private static final Map<ExerciseType, Set<String>> METRICS = Map.of(
            ExerciseType.SQUAT, Set.of("KNEE", "HIP", "TRUNK_INCLINATION", "SHANK_INCLINATION"),
            ExerciseType.LUNGE, Set.of("LEFT_KNEE", "RIGHT_KNEE", "HIP", "TRUNK_INCLINATION"),
            ExerciseType.PUSH_UP, Set.of("ELBOW", "BODY_ALIGNMENT"),
            ExerciseType.PLANK, Set.of("ELBOW", "BODY_ALIGNMENT", "KNEE"));

    public static PoseMeasurements parse(String json, ExerciseType expected) {
        return parse(json, expected, false);
    }

    public static PoseMeasurements parseViews(String json, ExerciseType expected) {
        return parse(json, expected, true);
    }

    private static PoseMeasurements parse(String json, ExerciseType expected, boolean viewAware) {
        require(json != null && json.getBytes(StandardCharsets.UTF_8).length <= 262144);
        // Reject duplicate keys rather than silently replacing measured evidence.
        var mapper = JsonMapper.builder().enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
        JsonNode root;
        try { root = mapper.readTree(json); }
        catch (RuntimeException e) { throw new IllegalArgumentException("Invalid measurement JSON"); }
        keys(root, "schemaVersion", "exerciseType", "measurementType", "sets");
        int version = viewAware ? 2 : 1;
        require(integer(root.get("schemaVersion"), version, version) == version && expected != null);
        require(expected.name().equals(root.path("exerciseType").asString()));
        boolean hold = expected == ExerciseType.PLANK;
        require((hold ? "HOLD" : "REPETITIONS").equals(root.path("measurementType").asString()));
        var setsNode = root.path("sets");
        require(setsNode.isArray() && setsNode.size() <= 100);
        List<SetMeasurement> sets = new ArrayList<>();
        int previousSet = 0;
        int totalRows = 0;
        for (var s : setsNode) {
            keys(s, hold ? (viewAware ? new String[]{"setNumber", "acceptedHoldMs", "measuredFrames", "angleRangesDeg", "cameraView"}
                            : new String[]{"setNumber", "acceptedHoldMs", "measuredFrames", "angleRangesDeg"})
                    : new String[]{"setNumber", "repetitions"});
            int number = integer(s.get("setNumber"), 1, 100);
            require(number > previousSet); previousSet = number;
            List<Repetition> reps = new ArrayList<>();
            Map<String, Range> ranges = new TreeMap<>();
            Long ms = null; Integer frames = null;
            CameraView holdView = null;
            if (hold) {
                if (viewAware) holdView = view(s.get("cameraView"));
                var time = s.get("acceptedHoldMs");
                require(time != null && time.isIntegralNumber() && time.canConvertToLong() && time.longValue() >= 0);
                ms = time.longValue();
                frames = integer(s.get("measuredFrames"), 0, Integer.MAX_VALUE);
                var r = s.get("angleRangesDeg");
                require(r != null && r.isObject());
                require(holdView == null || holdView == CameraView.SIDE || r.isEmpty());
                for (var entry : r.properties()) {
                    require(METRICS.get(expected).contains(entry.getKey()));
                    keys(entry.getValue(), "min", "max");
                    double min = angle(entry.getValue().get("min"));
                    double max = angle(entry.getValue().get("max"));
                    require(min <= max); ranges.put(entry.getKey(), new Range(min, max));
                }
            } else {
                var rows = s.get("repetitions"); require(rows != null && rows.isArray());
                totalRows += rows.size(); require(totalRows <= 2000);
                int previousRep = 0;
                for (var row : rows) {
                    keys(row, viewAware ? new String[]{"repetitionNumber", "side", "incomplete", "start", "lowest", "end", "cameraView"}
                            : new String[]{"repetitionNumber", "side", "incomplete", "start", "lowest", "end"});
                    CameraView cameraView = viewAware ? view(row.get("cameraView")) : null;
                    require(cameraView != CameraView.MIXED && (cameraView != CameraView.FRONT || expected == ExerciseType.SQUAT));
                    Set<String> allowed = cameraView == CameraView.FRONT ? FRONT_SQUAT_METRICS
                            : cameraView == null || cameraView == CameraView.SIDE ? METRICS.get(expected) : Set.of();
                    int rep = integer(row.get("repetitionNumber"), 1, 100000);
                    require(rep > previousRep); previousRep = rep;
                    var sideNode = row.get("side");
                    String side = sideNode == null || sideNode.isNull() ? null : sideNode.asString();
                    require(side == null || Set.of("LEFT", "RIGHT").contains(side));
                    var incomplete = row.get("incomplete"); require(incomplete != null && incomplete.isBoolean());
                    reps.add(new Repetition(rep, side, incomplete.booleanValue(), sample(row.get("start"), allowed),
                            sample(row.get("lowest"), allowed), sample(row.get("end"), allowed), cameraView));
                }
            }
            sets.add(new SetMeasurement(number, List.copyOf(reps), ms, frames, Map.copyOf(ranges), holdView));
        }
        return new PoseMeasurements(expected, List.copyOf(sets), viewAware);
    }
    private static CameraView view(JsonNode node) {
        require(node != null && node.isString());
        return CameraView.valueOf(node.asString());
    }
    private static Map<String, Double> sample(JsonNode node, Set<String> allowed) {
        if (node == null || node.isNull()) return Map.of();
        require(node.isObject()); Map<String, Double> result = new TreeMap<>();
        for (var e : node.properties()) {
            require(allowed.contains(e.getKey()));
            if (!e.getValue().isNull()) result.put(e.getKey(), angle(e.getValue()));
        }
        return Map.copyOf(result);
    }
    private static double angle(JsonNode node) {
        require(node != null && node.isNumber()); double value = node.doubleValue();
        require(Double.isFinite(value) && value >= 0 && value <= 180); return value;
    }
    private static int integer(JsonNode node, int min, int max) {
        require(node != null && node.isIntegralNumber() && node.canConvertToInt());
        int value = node.intValue(); require(value >= min && value <= max); return value;
    }
    private static void keys(JsonNode node, String... allowed) {
        require(node != null && node.isObject()); var names = Set.of(allowed);
        for (var e : node.properties()) require(names.contains(e.getKey()));
    }
    static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid pose measurement");
    }
}
