package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.security.JwtTokenProvider;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ExerciseRecordStatisticsIntegrationTests {
    private static final String PATH = "/api/v1/exercise-records";
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired ExerciseRecordRepository records;
    @Autowired JwtTokenProvider tokens;
    @Autowired JsonMapper mapper;
    MockMvc mvc;
    UserEntity user;
    String token;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        token = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
    }
    private ResultActions read(String query) throws Exception {
        return mvc.perform(get(PATH+query).header("Authorization", "Bearer "+token));
    }
    private long seed(String startedAt, ExerciseType type, Integer reps, Long hold, long duration, ExerciseSessionDetails details) {
        Instant start = Instant.parse(startedAt);
        var request = new ExerciseRecordCreateRequest(type, start, start.plusSeconds(120), duration, reps, hold, null, List.of(), details);
        assertTrue(request.isSessionDetailsValid(), "The fixture must obey the proposed details contract");
        return records.saveAndFlush(new ExerciseRecordEntity(user, UUID.randomUUID().toString(), start, mapper.writeValueAsString(request))).getId();
    }
    private long seed(String start) { return seed(start, ExerciseType.SQUAT, 1, null, 100, null); }
    private static ExerciseSessionDetails partial() {
        return new ExerciseSessionDetails(1, new Goal(3, 5, null),
                List.of(new SetResult(1, SetStatus.COMPLETED, 5, null), new SetResult(2, SetStatus.PARTIAL, 2, null)),
                EndReason.PARTIAL_RECORD_SAVED);
    }

    @Test void koreanMidnightMonthEndAndLeapDayUseStartedAtInAllViews() throws Exception {
        seed("2024-01-31T14:59:59.999999Z"); // Jan 31 in Seoul, outside February.
        long first = seed("2024-01-31T15:00:00Z");
        long last = seed("2024-02-29T14:59:59.999999Z"); // Ends in March, still belongs to Feb 29.
        seed("2024-02-29T15:00:00Z");
        read("?startDate=2024-02-01&endDate=2024-02-29&timezone=Asia/Seoul")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].recordId").value(last)).andExpect(jsonPath("$.content[1].recordId").value(first));
        read("/calendar?month=2024-02&timezone=Asia/Seoul").andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(2)).andExpect(jsonPath("$.days[0].date").value("2024-02-01"))
                .andExpect(jsonPath("$.days[1].date").value("2024-02-29"));
        read("/monthly-summary?month=2024-02&timezone=Asia/Seoul").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.workoutCount").value(2)).andExpect(jsonPath("$.totals.workoutDays").value(2))
                .andExpect(jsonPath("$.totals.totalDurationMs").value(200));
        read("?startDate=2024-02-29&endDate=2024-02-29&timezone=Asia/Seoul")
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].recordId").value(last));
        // The same instant belongs to March in Seoul but February in UTC.
        read("/calendar?month=2024-02&timezone=UTC").andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(1)).andExpect(jsonPath("$.days[0].date").value("2024-02-29"))
                .andExpect(jsonPath("$.days[0].workoutCount").value(2));
    }

    @Test void legacyPartialZeroAndPlankRecordsExposeSetCoverageInsteadOfInventedZeros() throws Exception {
        seed("2024-02-01T00:00:00Z", ExerciseType.SQUAT, 10, null, 1000, null);
        seed("2024-02-01T01:00:00Z", ExerciseType.LUNGE, 7, null, 2000, partial());
        var plank = new ExerciseSessionDetails(1, new Goal(1, null, 30000L),
                List.of(new SetResult(1, SetStatus.COMPLETED, null, 30000L)), EndReason.GOAL_COMPLETED);
        seed("2024-02-01T02:00:00Z", ExerciseType.PLANK, null, 30000L, 4000, plank);
        seed("2024-02-02T00:00:00Z", ExerciseType.PUSH_UP, 0, null, 500,
                new ExerciseSessionDetails(1, null, List.of(), EndReason.PARTIAL_RECORD_SAVED));
        seed("2024-02-02T01:00:00Z", ExerciseType.SQUAT, 2, null, 100,
                new ExerciseSessionDetails(1, new Goal(2, 5, null), null, null));
        read("/monthly-summary?month=2024-02&timezone=UTC").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.workoutCount").value(5)).andExpect(jsonPath("$.totals.workoutDays").value(2))
                .andExpect(jsonPath("$.totals.exerciseKinds").value(4)).andExpect(jsonPath("$.totals.totalDurationMs").value(7600))
                .andExpect(jsonPath("$.totals.totalRepetitions").value(19)).andExpect(jsonPath("$.totals.totalHoldDurationMs").value(30000))
                .andExpect(jsonPath("$.totals.completedSetCount").isEmpty()).andExpect(jsonPath("$.totals.knownCompletedSetCount").value(2))
                .andExpect(jsonPath("$.totals.recordsWithSetDetails").value(3)).andExpect(jsonPath("$.totals.recordsWithoutSetDetails").value(2));
        read("/calendar?month=2024-02&timezone=UTC").andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].workoutCount").value(3)).andExpect(jsonPath("$.days[1].workoutCount").value(2));
        read("?startDate=2024-02-01&endDate=2024-02-02&timezone=UTC").andExpect(jsonPath("$.totalElements").value(5));
    }

    @Test void emptyPeriodAndFullyCollectedSetCountsAreKnownZeroOrKnownTotals() throws Exception {
        read("/monthly-summary?month=2024-02&timezone=UTC").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.workoutCount").value(0)).andExpect(jsonPath("$.totals.workoutDays").value(0))
                .andExpect(jsonPath("$.totals.completedSetCount").value(0)).andExpect(jsonPath("$.totals.recordsWithoutSetDetails").value(0));
        read("/calendar?month=2024-02&timezone=UTC").andExpect(jsonPath("$.days").isEmpty());
        read("?startDate=2024-02-29&endDate=2024-02-29&timezone=UTC").andExpect(jsonPath("$.totalElements").value(0));
        seed("2024-02-01T00:00:00Z", ExerciseType.LUNGE, 7, null, 100, partial());
        seed("2024-02-01T01:00:00Z", ExerciseType.PUSH_UP, 0, null, 0,
                new ExerciseSessionDetails(1, null, List.of(), EndReason.PARTIAL_RECORD_SAVED));
        read("/monthly-summary?month=2024-02&timezone=UTC").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.completedSetCount").value(1)).andExpect(jsonPath("$.totals.knownCompletedSetCount").value(1));
    }

    @Test void dstSpringGapAndFallRepeatedHourHaveCorrectDayBoundsAndGrouping() throws Exception {
        for (String start : List.of("2024-03-10T04:59:59Z", "2024-03-10T05:00:00Z", "2024-03-10T06:59:59Z",
                "2024-03-10T07:00:00Z", "2024-03-11T04:00:00Z")) seed(start);
        read("?startDate=2024-03-10&endDate=2024-03-10&timezone=America/New_York")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        read("/calendar?month=2024-03&timezone=America/New_York").andExpect(status().isOk())
                .andExpect(jsonPath("$.days[1].date").value("2024-03-10")).andExpect(jsonPath("$.days[1].workoutCount").value(3));
        for (String start : List.of("2024-11-03T04:00:00Z", "2024-11-03T05:30:00Z", "2024-11-03T06:30:00Z",
                "2024-11-04T04:59:59Z", "2024-11-04T05:00:00Z")) seed(start);
        read("?startDate=2024-11-03&endDate=2024-11-03&timezone=America/New_York")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4));
        read("/calendar?month=2024-11&timezone=America/New_York").andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].date").value("2024-11-03")).andExpect(jsonPath("$.days[0].workoutCount").value(4));
    }

    @Test void rangeAndMonthErrorsUseExistingValidationResponse() throws Exception {
        for (String query : List.of("?startDate=2024-02-01", "?endDate=2024-02-29", "?timezone=UTC",
                "?startDate=2024-02-01&endDate=2024-02-29", "?startDate=2024-03-01&endDate=2024-02-29&timezone=UTC",
                "?startDate=2023-02-29&endDate=2023-03-01&timezone=UTC", "?startDate=2024-02-01&endDate=2024-02-29&timezone=Unknown/Zone",
                "/calendar?month=2024-13&timezone=UTC", "/calendar?month=2024-2&timezone=UTC", "/calendar?timezone=UTC",
                "/monthly-summary?month=2024-02", "/monthly-summary?month=2024-02&timezone=", "/monthly-summary?month=0000-01&timezone=UTC",
                "?startDate=2024-02-01&endDate=2024-02-29&timezone=UTC&page=-1",
                "?startDate=2024-02-01&endDate=2024-02-29&timezone=UTC&size=101")) {
            read(query).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.timestamp").isString());
        }
    }

    @Test void filteredAndLegacyPaginationKeepOriginalShapeAndTieBreaking() throws Exception {
        long first = seed("2024-02-01T00:00:00Z");
        long second = seed("2024-02-01T00:00:00Z");
        long third = seed("2024-02-01T00:00:00Z");
        seed("2024-03-01T00:00:00Z");
        String query = "?startDate=2024-02-01&endDate=2024-02-29&timezone=UTC&size=2";
        read(query).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.content[0].recordId").value(third)).andExpect(jsonPath("$.content[1].recordId").value(second));
        read(query+"&page=1").andExpect(jsonPath("$.content[0].recordId").value(first));
        read(query+"&page=10").andExpect(jsonPath("$.content").isEmpty()).andExpect(jsonPath("$.totalElements").value(3));
        read("").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20));
    }

    @Test void eachViewIsOwnerScopedAndRejectsInvalidOrWithdrawnUsers() throws Exception {
        seed("2024-02-01T00:00:00Z");
        var mine = user;
        user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.com", "unused"));
        seed("2024-02-02T00:00:00Z"); seed("2024-02-03T00:00:00Z"); user = mine;
        String month = "?month=2024-02&timezone=UTC";
        read("/monthly-summary"+month).andExpect(jsonPath("$.totals.workoutCount").value(1));
        read("/calendar"+month).andExpect(jsonPath("$.days.length()").value(1));
        read("?startDate=2024-02-01&endDate=2024-02-29&timezone=UTC").andExpect(jsonPath("$.totalElements").value(1));
        List<String> queries = List.of("/calendar"+month, "/monthly-summary"+month,
                "?startDate=2024-02-01&endDate=2024-02-29&timezone=UTC");
        for (String query : queries) {
            mvc.perform(get(PATH+query)).andExpect(status().isUnauthorized());
            mvc.perform(get(PATH+query).header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
            String deleted = tokens.createAccessToken(Long.MAX_VALUE,"deleted@example.com",Role.ROLE_USER);
            mvc.perform(get(PATH+query).header("Authorization", "Bearer "+deleted)).andExpect(status().isUnauthorized());
        }
        user.withdraw(); users.saveAndFlush(user);
        for (String query : queries) read(query).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("USER_WITHDRAWN"));
    }

    @Test void concurrentCandidateRetriesCreateOnlyOneStatisticalContribution() throws Exception {
        String body = ExerciseRecordIntegrationTests.BODY.replace("2026-11-02", "2024-02-01");
        String key = UUID.randomUUID().toString();
        var pool = Executors.newFixedThreadPool(4);
        try {
            var barrier = new CyclicBarrier(4);
            List<Future<Integer>> responses = new ArrayList<>();
            for (int i = 0; i < 4; i++) responses.add(pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return mvc.perform(post(PATH).header("Authorization", "Bearer "+token).header("X-Candidate-Id",key)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
            }));
            for (var response : responses) assertEquals(201, response.get(30,TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        mvc.perform(post(PATH).header("Authorization", "Bearer "+token).header("X-Candidate-Id",key)
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("\"repetitionCount\":10", "\"repetitionCount\":11")))
                .andExpect(status().isConflict());
        read("/monthly-summary?month=2024-02&timezone=UTC").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.workoutCount").value(1)).andExpect(jsonPath("$.totals.totalRepetitions").value(10))
                .andExpect(jsonPath("$.totals.totalDurationMs").value(120000));
        read("/calendar?month=2024-02&timezone=UTC").andExpect(jsonPath("$.days[0].workoutCount").value(1));
    }

    @Test void legacyOverflowSaturatesWithoutFailingMonthlySummary() throws Exception {
        seed("2024-02-01T00:00:00Z",ExerciseType.SQUAT,0,null,Long.MAX_VALUE,null);
        seed("2024-02-02T00:00:00Z",ExerciseType.SQUAT,0,null,1,null);
        read("/monthly-summary?month=2024-02&timezone=UTC").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.totalDurationMs").value(Long.MAX_VALUE));
    }
}
