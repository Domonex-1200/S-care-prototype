package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.exerciserecord.details.SessionDetailsValidator;
import java.util.*;
import static com.scare.backend.domain.posefeedback.PoseMeasurements.require;

/** Development guide §4 pilot ONLY. Deliberately not a Spring bean or production score writer. */
public final class PilotPoseScorer {
    public static final String VERSION = "pilot-1";
    public enum Status { MET, NOT_MET, NOT_EVALUABLE }
    public record Evidence(String evidenceId, int setNumber, Integer repetitionNumber, String sample,
                           String metric, Double observedDeg, PoseMeasurements.Range observedRangeDeg,
                           Status status, Double score) {}
    public record SetScore(int setNumber, int acceptedRepetitions, int evaluatedRepetitions,
                           Long acceptedHoldMs, Double score, List<Evidence> evidence) {}
    public record Result(String rubricVersion, String approval, Integer score, List<SetScore> sets) {}
    private record Item(Evidence evidence, double weight) {}

    public Result evaluate(PoseMeasurements input, ExerciseSessionDetails details) {
        require(input != null && input.exerciseType() != null && input.sets() != null);
        require(details != null && details.sets() != null && !details.sets().isEmpty());
        boolean hold = input.exerciseType() == ExerciseType.PLANK;
        long total = 0;
        for (var actual : details.sets()) {
            require(actual != null && (hold ? actual.holdDurationMs() != null : actual.repetitionCount() != null));
            long value = hold ? actual.holdDurationMs() : actual.repetitionCount();
            require(value >= 0);
            try { total = Math.addExact(total, value); }
            catch (ArithmeticException e) { throw new IllegalArgumentException("Invalid accepted performance"); }
        }
        require(hold || total <= Integer.MAX_VALUE);
        require(SessionDetailsValidator.isValid(details, input.exerciseType(), hold ? null : (int) total, hold ? total : null));
        require(details.endReason() == ExerciseSessionDetails.EndReason.GOAL_COMPLETED);
        Map<Integer, PoseMeasurements.SetMeasurement> measured = new HashMap<>();
        input.sets().forEach(s -> { require(s.number() <= details.sets().size()); measured.put(s.number(), s); });
        List<SetScore> results = new ArrayList<>();
        List<Double> overallValues = new ArrayList<>();
        for (var actual : details.sets()) {
            var s = measured.get(actual.setNumber());
            List<Evidence> evidence = new ArrayList<>(); List<Double> repScores = new ArrayList<>();
            Double score = null;
            if (hold && s != null) {
                require(Objects.equals(s.acceptedHoldMs(), actual.holdDurationMs()));
                var items = List.of(range(s, "BODY_ALIGNMENT", 170, 180, .5),
                        range(s, "ELBOW", 80, 100, .3), range(s, "KNEE", 165, 180, .2));
                items.forEach(i -> evidence.add(i.evidence()));
                long minimum = Math.min(5000, details.goal().holdDurationMsPerSet());
                if (s.measuredFrames() >= 15 && s.acceptedHoldMs() >= minimum && items.stream().allMatch(i -> i.evidence().score() != null))
                    score = weighted(items);
                if (score != null) overallValues.add(score);
            } else if (!hold && s != null) {
                for (var rep : s.repetitions()) {
                    require(rep.number() <= actual.repetitionCount());
                    var items = items(input.exerciseType(), s.number(), rep);
                    items.forEach(i -> evidence.add(i.evidence()));
                    boolean required = switch (input.exerciseType()) {
                        case SQUAT -> rep.lowest().containsKey("KNEE");
                        case LUNGE -> rep.side() != null && rep.lowest().containsKey(rep.side() + "_KNEE");
                        case PUSH_UP -> rep.lowest().containsKey("ELBOW") && rep.lowest().containsKey("BODY_ALIGNMENT");
                        default -> false;
                    };
                    double weight = items.stream().filter(i -> i.evidence().score() != null).mapToDouble(Item::weight).sum();
                    if (!rep.incomplete() && required && weight >= .7 - 1e-10) repScores.add(weighted(items));
                }
                int n = actual.repetitionCount();
                int minimum = Math.max(Math.min(2, n), (int) Math.ceil(.7 * n));
                if (n > 0 && repScores.size() >= minimum) {
                    score = repScores.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
                    overallValues.addAll(repScores);
                }
            }
            results.add(new SetScore(actual.setNumber(), hold ? 0 : actual.repetitionCount(), repScores.size(),
                    actual.holdDurationMs(), score, List.copyOf(evidence)));
        }
        long evaluated = results.stream().filter(s -> s.score() != null).count();
        Integer overall = evaluated >= Math.ceil(.7 * details.sets().size()) && !overallValues.isEmpty()
                ? (int) Math.round(overallValues.stream().mapToDouble(Double::doubleValue).average().orElseThrow()) : null;
        return new Result(VERSION, "UNAPPROVED_PILOT", overall, List.copyOf(results));
    }
    private List<Item> items(ExerciseType type, int set, PoseMeasurements.Repetition r) {
        var low = r.lowest();
        return switch (type) {
            case SQUAT -> List.of(item(set, r.number(), "lowest", "KNEE", low.get("KNEE"), 65, 100, .5),
                    item(set, r.number(), "lowest", "TRUNK_MINUS_SHANK", difference(low), -180, 15, .3),
                    item(set, r.number(), "lowest", "HIP", low.get("HIP"), 70, 110, .2));
            case LUNGE -> List.of(item(set, r.number(), "lowest", r.side() == null ? "FRONT_KNEE" : r.side() + "_KNEE",
                    r.side() == null ? null : low.get(r.side() + "_KNEE"), 65, 100, .55),
                    item(set, r.number(), "lowest", "TRUNK_INCLINATION", low.get("TRUNK_INCLINATION"), 0, 10, .3),
                    item(set, r.number(), "lowest", "HIP", r.side() == null ? null : low.get("HIP"), 70, 110, .15));
            case PUSH_UP -> List.of(item(set, r.number(), "lowest", "ELBOW", low.get("ELBOW"), 80, 100, .45),
                    item(set, r.number(), "lowest", "BODY_ALIGNMENT", low.get("BODY_ALIGNMENT"), 170, 180, .35),
                    item(set, r.number(), "end", "ELBOW", r.end().get("ELBOW"), 160, 180, .2));
            default -> throw new IllegalArgumentException("Repetition type required");
        };
    }
    private Double difference(Map<String, Double> values) {
        return values.containsKey("TRUNK_INCLINATION") && values.containsKey("SHANK_INCLINATION")
                ? values.get("TRUNK_INCLINATION") - values.get("SHANK_INCLINATION") : null;
    }
    private Item range(PoseMeasurements.SetMeasurement s, String metric, double min, double max, double weight) {
        var range = s.ranges().get(metric);
        var item = item(s.number(), null, "valid-range", metric,
                range == null ? null : (distance(range.min(), min, max) >= distance(range.max(), min, max) ? range.min() : range.max()), min, max, weight);
        var e = item.evidence();
        return new Item(new Evidence(e.evidenceId(), e.setNumber(), null, e.sample(), metric, null, range, e.status(), e.score()), weight);
    }
    private Item item(int set, Integer rep, String sample, String metric, Double value, double min, double max, double weight) {
        double d = value == null ? 0 : distance(value, min, max);
        return new Item(new Evidence("s" + set + (rep == null ? "" : "-r" + rep) + "-" + sample + "-" + metric,
                set, rep, sample, metric, value, null, value == null ? Status.NOT_EVALUABLE : d == 0 ? Status.MET : Status.NOT_MET,
                value == null ? null : Math.max(0, 100 * (1 - d / 30))), weight);
    }
    private double distance(double value, double min, double max) { return Math.max(0, Math.max(min - value, value - max)); }
    private double weighted(List<Item> items) {
        double denominator = items.stream().filter(i -> i.evidence().score() != null).mapToDouble(Item::weight).sum();
        return items.stream().filter(i -> i.evidence().score() != null).mapToDouble(i -> i.weight() * i.evidence().score()).sum() / denominator;
    }
}
