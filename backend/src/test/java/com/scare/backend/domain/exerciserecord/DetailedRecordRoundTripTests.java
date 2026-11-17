package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.user.UserEntity;
import com.scare.backend.domain.user.UserRepository;
import com.scare.backend.global.security.JwtTokenProvider;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class DetailedRecordRoundTripTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;
    @Autowired JsonMapper mapper;
    MockMvc mvc;
    String token;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var user = users.saveAndFlush(new UserEntity(UUID.randomUUID() + "@example.com", "unused"));
        token = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
    }

    @Test void detailedAnglesAndSetsSurviveSaveReadAndRetry() throws Exception {
        String body;
        try (var stream = getClass().getResourceAsStream("/posefeedback/squat-2x12-request.json")) {
            body = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String candidate = UUID.randomUUID().toString();
        var expected = mapper.readTree(body);
        var saved = mvc.perform(post("/api/v1/exercise-records").header("Authorization", "Bearer " + token)
                .header("X-Candidate-Id", candidate).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse();
        var record = mapper.readTree(saved.getContentAsString());
        long id = record.path("recordId").asLong();
        assertEquals(expected.get("poseMeasurements"), record.get("poseMeasurements"));
        assertEquals(expected.get("sessionDetails"), record.get("sessionDetails"));
        var detail = mvc.perform(get("/api/v1/exercise-records/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertEquals(record, mapper.readTree(detail.getContentAsString()));
        mvc.perform(post("/api/v1/exercise-records").header("Authorization", "Bearer " + token)
                .header("X-Candidate-Id", candidate).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.recordId").value(id));
        mvc.perform(post("/api/v1/exercise-records").header("Authorization", "Bearer " + token)
                .header("X-Candidate-Id", candidate).contentType(MediaType.APPLICATION_JSON)
                .content(body.replace("\"KNEE\":90", "\"KNEE\":91").replace("\"KNEE\": 90", "\"KNEE\": 91")))
                .andExpect(status().isConflict());
        // Lists retain set totals while detailed angles are fetched only when opening a record.
        mvc.perform(get("/api/v1/exercise-records").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].sessionDetails.sets.length()").value(2))
                .andExpect(jsonPath("$.content[0].poseMeasurements").doesNotExist());
    }
}
