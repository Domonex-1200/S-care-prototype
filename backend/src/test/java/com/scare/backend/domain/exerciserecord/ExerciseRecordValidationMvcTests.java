package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.global.error.GlobalExceptionHandler;
import jakarta.validation.Valid;
import java.time.Instant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tests binding/validation/advice only; the harness is not a record API or persistence implementation. */
class ExerciseRecordValidationMvcTests {
    private static final String PATH = "/test-only/summary-validation";
    private static LocalValidatorFactoryBean validator;
    private static MockMvc mvc;

    @BeforeAll
    static void setUp() {
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new ValidationHarness())
                .setValidator(validator)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterAll
    static void tearDown() {
        validator.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQUAT", "LUNGE", "PUSH_UP", "PLANK"})
    void validSummaryBindsAndPreservesUnitsAndNulls(String type) throws Exception {
        boolean plank = type.equals("PLANK");
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content(body(type, "2026-11-02T09:02:00Z", "120000",
                                plank ? "null" : "10", plank ? "90000" : "null")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exerciseType").value(type))
                .andExpect(jsonPath("$.durationMs").value(120000))
                .andExpect(plank ? jsonPath("$.repetitionCount").doesNotExist()
                        : jsonPath("$.repetitionCount").value(10))
                .andExpect(plank ? jsonPath("$.holdDurationMs").value(90000)
                        : jsonPath("$.holdDurationMs").doesNotExist())
                .andExpect(jsonPath("$.performanceValid").doesNotExist())
                .andExpect(jsonPath("$.timeOrderValid").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{", "null",
            "{\"exerciseType\":\"PUSHUP\"}",
            "{\"startedAt\":\"not-an-instant\"}"
    })
    void bindingAndMissingFieldErrorsUseCommonResponse(String json) throws Exception {
        expectValidationError(json);
    }

    @Test
    void crossFieldAndRangeConstraintsAreActuallyInvokedByMvc() throws Exception {
        expectValidationError(body("PLANK", "2026-11-02T09:02:00Z", "120000", "0", "90000"));
        expectValidationError(body("SQUAT", "2026-11-02T09:02:00Z", "120000", "10", "0"));
        expectValidationError(body("SQUAT", "2026-11-02T08:59:59Z", "120000", "10", "null"));
        expectValidationError(body("SQUAT", "2026-11-02T09:02:00Z", "-1", "10", "null"));
        expectValidationError(body("SQUAT", "2026-11-02T09:02:00Z", "null", "10", "null"));
    }

    private static void expectValidationError(String json) throws Exception {
        var response = mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.length()").value(3))
                .andReturn().getResponse();
        String timestamp = com.jayway.jsonpath.JsonPath.read(response.getContentAsString(), "$.timestamp");
        assertDoesNotThrow(() -> Instant.parse(timestamp));
    }

    private static String body(String type, String end, String duration, String repetitions, String hold) {
        return """
                {"exerciseType":"%s","startedAt":"2026-11-02T09:00:00Z",
                 "endedAt":"%s","durationMs":%s,"repetitionCount":%s,
                 "holdDurationMs":%s,"score":null,"feedbackCodes":[]}
                """.formatted(type, end, duration, repetitions, hold);
    }

    @RestController
    static class ValidationHarness {
        @PostMapping(PATH)
        ExerciseRecordCreateRequest validate(@Valid @RequestBody ExerciseRecordCreateRequest request) {
            return request;
        }
    }
}
