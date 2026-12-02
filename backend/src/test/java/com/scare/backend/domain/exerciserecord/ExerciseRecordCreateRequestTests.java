package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExerciseRecordCreateRequestTests {
    private static final Instant START = Instant.parse("2026-11-02T09:00:00Z");
    private static ValidatorFactory factory;
    private static Validator validator;
    private final JsonMapper mapper = JsonMapper.builder().build();

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @ParameterizedTest
    @EnumSource(value = ExerciseType.class, names = {"SQUAT", "LUNGE", "PUSH_UP"})
    void repetitionsAllowRealZeroButRequireInapplicableHoldToBeNull(ExerciseType type) {
        assertValid(request(type, 0, null));
        assertValid(request(type, 10, null));
        assertInvalid(request(type, null, null));
        assertInvalid(request(type, -1, null));
        assertInvalid(request(type, 10, 0L));
        assertInvalid(request(type, null, 100L));
    }

    @Test
    void plankRequiresHoldAndDoesNotAcceptZeroAsAnInapplicableRepetitionCount() {
        assertValid(request(ExerciseType.PLANK, null, 0L));
        assertValid(request(ExerciseType.PLANK, null, 90000L));
        assertInvalid(request(ExerciseType.PLANK, null, null));
        assertInvalid(request(ExerciseType.PLANK, null, -1L));
        assertInvalid(request(ExerciseType.PLANK, 0, 90000L));
        assertInvalid(request(ExerciseType.PLANK, 1, null));
    }

    @ParameterizedTest
    @MethodSource("invalidRequiredFields")
    void missingFieldsAndInvalidTimesAreRejected(ExerciseType type, Instant start, Instant end, Long duration) {
        assertInvalid(new ExerciseRecordCreateRequest(type, start, end, duration, 10, null, null, List.of()));
    }

    static Stream<Arguments> invalidRequiredFields() {
        return Stream.of(
                Arguments.of(null, START, START, 0L),
                Arguments.of(ExerciseType.SQUAT, null, START, 0L),
                Arguments.of(ExerciseType.SQUAT, START, null, 0L),
                Arguments.of(ExerciseType.SQUAT, START, START, null),
                Arguments.of(ExerciseType.SQUAT, START, START, -1L),
                Arguments.of(ExerciseType.SQUAT, START, START.minusNanos(1), 100L));
    }

    @Test
    void monotonicDurationIsNotRecalculatedFromUtcAndEqualInstantsAreAllowed() {
        var request = new ExerciseRecordCreateRequest(
                ExerciseType.SQUAT, START, START, 120000L, 10, null, null, List.of());
        assertValid(request);
        assertEquals(120000L, request.durationMs());
        assertValid(new ExerciseRecordCreateRequest(
                ExerciseType.SQUAT, START, START, 0L, 0, null, null, null));
    }

    @Test
    void optionalTimingRoundTripsAndRejectsDurationsOutsideTheirPhaseOrder() {
        var goal = new ExerciseSessionDetails.Goal(3, 5, null);
        var sets = List.of(new ExerciseSessionDetails.SetResult(1, ExerciseSessionDetails.SetStatus.COMPLETED, 5, null));
        var reason = ExerciseSessionDetails.EndReason.PARTIAL_RECORD_SAVED;
        var valid = new ExerciseRecordCreateRequest(ExerciseType.SQUAT, START, START, 45_000L, 5, null, null, List.of(),
                new ExerciseSessionDetails(1, goal, sets, reason, new ExerciseSessionDetails.Timing(45_000L, 10_000L, 40_000L)));
        assertValid(valid);
        assertEquals(valid, mapper.readValue(mapper.writeValueAsString(valid), ExerciseRecordCreateRequest.class));
        for (var invalid : List.of(new ExerciseSessionDetails.Timing(45_001L, 10_000L, 40_000L),
                new ExerciseSessionDetails.Timing(45_000L, 40_000L, 10_000L),
                new ExerciseSessionDetails.Timing(45_000L, 10_000L, 46_000L),
                new ExerciseSessionDetails.Timing(45_000L, null, 40_000L))) {
            assertInvalid(new ExerciseRecordCreateRequest(ExerciseType.SQUAT, START, START, 45_000L, 5, null, null, List.of(),
                    new ExerciseSessionDetails(1, goal, sets, reason, invalid)));
        }
    }

    @Test
    void wireFieldsRoundTripWithoutLeakingValidationProperties() {
        var request = request(ExerciseType.PLANK, null, 90000L);
        var json = mapper.readTree(mapper.writeValueAsString(request));
        assertEquals(8, json.size());
        assertEquals("PLANK", json.get("exerciseType").asText());
        assertEquals(START, Instant.parse(json.get("startedAt").asText()));
        assertTrue(json.get("repetitionCount").isNull());
        assertTrue(json.get("score").isNull());
        assertEquals(90000L, json.get("holdDurationMs").asLong());
        assertFalse(json.has("performanceValid"));
        assertFalse(json.has("timeOrderValid"));
        assertEquals(request, mapper.readValue(json.toString(), ExerciseRecordCreateRequest.class));
    }

    @Test
    void unsupportedExerciseTypeIsRejectedDuringJsonBinding() {
        String json = mapper.writeValueAsString(request(ExerciseType.SQUAT, 10, null))
                .replace("SQUAT", "PUSHUP");
        assertThrows(tools.jackson.core.JacksonException.class,
                () -> mapper.readValue(json, ExerciseRecordCreateRequest.class));
    }

    @Test
    void missingJsonDurationRemainsNullInsteadOfSilentlyBecomingZero() {
        var request = mapper.readValue("""
                {"exerciseType":"SQUAT","startedAt":"2026-11-02T09:00:00Z",
                 "endedAt":"2026-11-02T09:00:00Z","repetitionCount":0}
                """, ExerciseRecordCreateRequest.class);
        assertTrue(validator.validate(request).stream()
                .anyMatch(v -> v.getPropertyPath().toString().equals("durationMs")));
    }

    private static ExerciseRecordCreateRequest request(ExerciseType type, Integer repetitions, Long hold) {
        return new ExerciseRecordCreateRequest(
                type, START, START.plusSeconds(120), 120000L, repetitions, hold, null, List.of());
    }

    private static void assertValid(ExerciseRecordCreateRequest request) {
        assertTrue(validator.validate(request).isEmpty());
    }

    private static void assertInvalid(ExerciseRecordCreateRequest request) {
        assertFalse(validator.validate(request).isEmpty());
    }
}
