package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.exerciserecord.details.SessionDetailsValidator;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.EndReason.*;
import static com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.SetStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class ExerciseSessionDetailsValidationTests {
    private static final ExerciseSessionDetails.Goal GOAL = new ExerciseSessionDetails.Goal(2, 5, null);
    private static final ExerciseSessionDetails.SetResult FIRST = set(1, COMPLETED, 5);
    private static final ExerciseSessionDetails.SetResult SECOND = set(2, COMPLETED, 5);

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidDetails")
    void inconsistentCollectedDetailsAreRejected(String name, ExerciseSessionDetails details) {
        assertFalse(SessionDetailsValidator.isValid(details, ExerciseType.SQUAT, 10, null));
    }

    static Stream<Arguments> invalidDetails() {
        return Stream.of(
                Arguments.of("missing version", details(null, GOAL, List.of(FIRST, SECOND), GOAL_COMPLETED)),
                Arguments.of("future version", details(2, GOAL, List.of(FIRST, SECOND), GOAL_COMPLETED)),
                Arguments.of("zero set goal", details(1, new ExerciseSessionDetails.Goal(0, 5, null), null, null)),
                Arguments.of("zero rep goal", details(1, new ExerciseSessionDetails.Goal(2, 0, null), null, null)),
                Arguments.of("missing applicable target", details(1, new ExerciseSessionDetails.Goal(2, null, null), null, null)),
                Arguments.of("wrong target unit", details(1, new ExerciseSessionDetails.Goal(2, 5, 0L), null, null)),
                Arguments.of("overflowing repetition goal", details(1, new ExerciseSessionDetails.Goal(2, Integer.MAX_VALUE, null), null, null)),
                Arguments.of("missing set status", details(1, GOAL, List.of(set(1, null, 10)), null)),
                Arguments.of("missing set number", details(1, GOAL, List.of(new ExerciseSessionDetails.SetResult(null, PARTIAL, 0, null)), null)),
                Arguments.of("duplicate set numbers", details(1, GOAL, List.of(FIRST, FIRST), null)),
                Arguments.of("skipped set number", details(1, GOAL, List.of(SECOND), null)),
                Arguments.of("null set entry", details(1, GOAL, java.util.Arrays.asList(FIRST, null), null)),
                Arguments.of("negative performance", details(1, GOAL, List.of(set(1, PARTIAL, -1)), null)),
                Arguments.of("missing applicable performance", details(1, GOAL, List.of(set(1, PARTIAL, null)), null)),
                Arguments.of("inapplicable hold zero", details(1, GOAL, List.of(new ExerciseSessionDetails.SetResult(1, COMPLETED, 10, 0L)), null)),
                Arguments.of("different aggregate", details(1, GOAL, List.of(FIRST), null)),
                Arguments.of("partial before another set", details(1, GOAL, List.of(set(1, PARTIAL, 0), set(2, COMPLETED, 10)), null)),
                Arguments.of("completed below target", details(1, GOAL, List.of(set(1, COMPLETED, 4), set(2, COMPLETED, 6)), null)),
                Arguments.of("partial reaches target", details(1, GOAL, List.of(FIRST, set(2, PARTIAL, 5)), null)),
                Arguments.of("more sets than goal", details(1, GOAL, List.of(FIRST, SECOND, set(3, PARTIAL, 0)), null)),
                Arguments.of("completed reason without goal", details(1, null, List.of(FIRST, SECOND), GOAL_COMPLETED)),
                Arguments.of("completed reason without collected sets", details(1, GOAL, null, GOAL_COMPLETED)),
                Arguments.of("completed reason before goal", details(1, GOAL, List.of(set(1, COMPLETED, 10)), GOAL_COMPLETED)),
                Arguments.of("partial reason after full goal", details(1, GOAL, List.of(FIRST, SECOND), PARTIAL_RECORD_SAVED)),
                Arguments.of("discard is not a saved record", details(1, GOAL, List.of(FIRST, SECOND), RECORD_DISCARDED)),
                Arguments.of("empty results with nonzero aggregate", details(1, null, List.of(), PARTIAL_RECORD_SAVED)));
    }

    @Test
    void unknownEmptyAndActualZeroAreDifferentAndNoValuesAreInferred() {
        assertTrue(SessionDetailsValidator.isValid(null, ExerciseType.SQUAT, 10, null));
        assertTrue(SessionDetailsValidator.isValid(details(1, null, null, null), ExerciseType.SQUAT, 10, null));
        assertTrue(SessionDetailsValidator.isValid(details(1, null, List.of(), PARTIAL_RECORD_SAVED), ExerciseType.SQUAT, 0, null));
        assertTrue(SessionDetailsValidator.isValid(details(1, GOAL, List.of(set(1, PARTIAL, 0)), PARTIAL_RECORD_SAVED), ExerciseType.SQUAT, 0, null));
        assertTrue(SessionDetailsValidator.isValid(details(1, GOAL, List.of(FIRST), PARTIAL_RECORD_SAVED), ExerciseType.SQUAT, 5, null));
        // Preserve reported over-target values rather than silently capping the actual performance.
        assertTrue(SessionDetailsValidator.isValid(details(1, GOAL, List.of(FIRST, set(2, COMPLETED, 6)), GOAL_COMPLETED), ExerciseType.SQUAT, 11, null));
    }

    @Test
    void plankUsesMillisecondsAndDetectsLongOverflowWithoutWrapping() {
        var goal = new ExerciseSessionDetails.Goal(2, null, 30000L);
        var sets = List.of(new ExerciseSessionDetails.SetResult(1, COMPLETED, null, 30000L),
                new ExerciseSessionDetails.SetResult(2, PARTIAL, null, 500L));
        assertTrue(SessionDetailsValidator.isValid(details(1, goal, sets, PARTIAL_RECORD_SAVED), ExerciseType.PLANK, null, 30500L));
        assertFalse(SessionDetailsValidator.isValid(details(1, goal, sets, PARTIAL_RECORD_SAVED), ExerciseType.PLANK, null, 30L));
        assertFalse(SessionDetailsValidator.isValid(details(1, new ExerciseSessionDetails.Goal(2, null, Long.MAX_VALUE), null, null), ExerciseType.PLANK, null, 0L));
        var overflow = List.of(new ExerciseSessionDetails.SetResult(1, COMPLETED, null, Long.MAX_VALUE),
                new ExerciseSessionDetails.SetResult(2, COMPLETED, null, 1L));
        assertFalse(SessionDetailsValidator.isValid(details(1, null, overflow, null), ExerciseType.PLANK, null, 0L));
        assertFalse(SessionDetailsValidator.isValid(details(1, null, List.of(new ExerciseSessionDetails.SetResult(1, PARTIAL, 0, 0L)), null), ExerciseType.PLANK, null, 0L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "\"UNKNOWN\""})
    void numericAndUnknownEndReasonsAreNotEnumOrdinals(String reason) {
        assertThrows(tools.jackson.core.JacksonException.class, () -> JsonMapper.builder().build()
                .readValue("{\"schemaVersion\":1,\"endReason\":" + reason + "}", ExerciseSessionDetails.class));
    }

    @Test
    void setListIsFrozenAndLegacyRequestSerializationStaysUnchanged() {
        var mutable = new ArrayList<>(List.of(FIRST));
        var details = details(1, GOAL, mutable, PARTIAL_RECORD_SAVED);
        mutable.clear();
        assertEquals(List.of(FIRST), details.sets());
        assertThrows(UnsupportedOperationException.class, () -> details.sets().clear());
        var mapper = JsonMapper.builder().build();
        var legacy = mapper.readValue(ExerciseRecordIntegrationTests.BODY, ExerciseRecordCreateRequest.class);
        assertNull(legacy.sessionDetails());
        assertFalse(mapper.readTree(mapper.writeValueAsString(legacy)).has("sessionDetails"));
        assertEquals(legacy, mapper.readValue(ExerciseRecordIntegrationTests.BODY.strip().replace("}", ",\"sessionDetails\":null}"), ExerciseRecordCreateRequest.class));
    }

    private static ExerciseSessionDetails details(Integer version, ExerciseSessionDetails.Goal goal,
            List<ExerciseSessionDetails.SetResult> sets, ExerciseSessionDetails.EndReason reason) {
        return new ExerciseSessionDetails(version, goal, sets, reason);
    }

    private static ExerciseSessionDetails.SetResult set(int number, ExerciseSessionDetails.SetStatus status, Integer reps) {
        return new ExerciseSessionDetails.SetResult(number, status, reps, null);
    }
}
