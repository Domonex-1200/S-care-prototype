package com.scare.backend.domain.exerciserecord.details;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import static com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.EndReason.*;
import static com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.SetStatus.*;

/** Pure validation shared by record creation and future routine item summaries. */
public final class SessionDetailsValidator {
    private SessionDetailsValidator() {}

    public static boolean isValid(ExerciseSessionDetails details, ExerciseType type, Integer repetitions, Long holdMs) {
        if (details == null) return true; // Old clients and historical payloads are uncollected, not empty.
        if (!Integer.valueOf(1).equals(details.schemaVersion()) || details.endReason() == RECORD_DISCARDED) return false;
        if (type == null) return true; // The outer required-field constraint reports this.
        boolean plank = type == ExerciseType.PLANK;
        var goal = details.goal();
        Long target = null;
        if (goal != null) {
            if (goal.setCount() == null || goal.setCount() <= 0) return false;
            target = performance(plank, goal.repetitionsPerSet(), goal.holdDurationMsPerSet());
            if (target == null || target <= 0) return false;
            try {
                long totalGoal = Math.multiplyExact(target, goal.setCount().longValue());
                if (!plank && totalGoal > Integer.MAX_VALUE) return false;
            } catch (ArithmeticException e) { return false; }
        }

        var sets = details.sets();
        if (sets == null) return details.endReason() != GOAL_COMPLETED;
        if (goal != null && sets.size() > goal.setCount()) return false;
        long sum = 0;
        int completed = 0;
        for (int index = 0; index < sets.size(); index++) {
            var set = sets.get(index);
            if (set == null || set.setNumber() == null || set.setNumber() != index + 1 || set.status() == null) return false;
            Long actual = performance(plank, set.repetitionCount(), set.holdDurationMs());
            if (actual == null) return false;
            if (set.status() == PARTIAL && index != sets.size() - 1) return false;
            if (target != null && (set.status() == COMPLETED ? actual < target : actual >= target)) return false;
            if (set.status() == COMPLETED) completed++;
            try { sum = Math.addExact(sum, actual); }
            catch (ArithmeticException e) { return false; }
        }
        Long total = performance(plank, repetitions, holdMs);
        if (total == null || total != sum) return false;
        boolean goalCompleted = goal != null && completed == goal.setCount();
        if (details.endReason() == GOAL_COMPLETED && !goalCompleted) return false;
        return details.endReason() != PARTIAL_RECORD_SAVED || !goalCompleted;
    }

    private static Long performance(boolean plank, Integer repetitions, Long holdMs) {
        if (plank) return repetitions == null && holdMs != null && holdMs >= 0 ? holdMs : null;
        return holdMs == null && repetitions != null && repetitions >= 0 ? repetitions.longValue() : null;
    }
}
