package com.scare.backend.domain.routine;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.global.error.*;
import java.util.*;

final class RoutineInput {
    private RoutineInput() {}
    static void name(String name) {
        if (name == null || name.isBlank() || name.length() > 100 || !name.equals(name.strip())
                || name.codePoints().anyMatch(Character::isISOControl)) invalid();
    }
    static List<RoutineItem> items(List<RoutineWriteRequest.Item> items, Set<String> retainedIds) {
        if (items == null || items.isEmpty() || items.size() > 100) invalid();
        var seen = new HashSet<String>();
        var result = new ArrayList<RoutineItem>();
        for (var item : items) {
            if (item == null || item.exerciseType() == null || item.goal() == null
                    || item.restAfterMs() == null || item.restAfterMs() < 0) invalid();
            var goal = item.goal();
            if (goal.setCount() == null || goal.setCount() <= 0) invalid();
            if (item.exerciseType() == ExerciseType.PLANK) {
                if (goal.repetitionsPerSet() != null || goal.holdDurationMsPerSet() == null
                        || goal.holdDurationMsPerSet() <= 0
                        || goal.holdDurationMsPerSet() > Long.MAX_VALUE / goal.setCount()) invalid();
            } else if (goal.holdDurationMsPerSet() != null || goal.repetitionsPerSet() == null
                    || goal.repetitionsPerSet() <= 0
                    || (long) goal.repetitionsPerSet() * goal.setCount() > Integer.MAX_VALUE) invalid();
            String id = item.routineItemId();
            if (id == null) id = UUID.randomUUID().toString();
            else if (!retainedIds.contains(id)) invalid();
            if (!seen.add(id)) invalid();
            result.add(new RoutineItem(id, result.size() + 1, item));
        }
        return result;
    }
    static void revision(Long revision) { if (revision == null || revision < 0) invalid(); }
    static void invalid() { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
}
