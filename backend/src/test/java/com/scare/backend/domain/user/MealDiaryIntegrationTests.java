package com.scare.backend.domain.user;

import com.scare.backend.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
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
class MealDiaryIntegrationTests {
    private static final String PATH = "/api/v1/users/me/meal-diary";
    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository users;
    @Autowired private MealDiaryRepository diaries;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private JsonMapper json;
    private MockMvc mvc;
    private UserEntity member;
    private String bearer;
    private final long day = LocalDate.now(ZoneOffset.UTC).minusDays(1).toEpochDay();
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        member = member();
        bearer = bearer(member);
    }

    @Test
    void authenticatedDevicesReadSameDiaryAndStaleWritesCannotOverrideIt() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", bearer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(0));

        save(bearer, 0, diary("두부 현미밥")).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        String secondDevice = bearer(member);
        mvc.perform(get(PATH).header("Authorization", secondDevice)).andExpect(status().isOk())
                .andExpect(jsonPath("$.diary.entries[0].name").value("두부 현미밥"))
                .andExpect(jsonPath("$.diary.completeDays[0]").value((int) day));
        save(secondDevice, 1, diary("수정한 식사")).andExpect(status().isOk());
        save(bearer, 1, diary("이전 화면의 식사")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEAL_DIARY_CHANGED"));
        save(secondDevice, 1, diary("수정한 식사")).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        mvc.perform(get(PATH).header("Authorization", bearer(member()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.diary.entries").isEmpty());
        assertTrue(diaries.findById(member.getId()).isPresent());
    }

    @Test
    void oldDeviceImportMergesAndCannotResurrectDeletedEntriesOnRetry() throws Exception {
        save(bearer, 0, diary("서버 기록")).andExpect(status().isOk());
        UUID importId = UUID.randomUUID();
        var entry = new MealDiaryValues.Entry(UUID.randomUUID(), day, MealDiaryValues.Slot.DINNER, "기존 기기 기록", 300, 620.0, 24.0);
        var legacy = new MealDiaryValues(MealDiaryValues.Goal.GAIN, Set.of(), List.of(entry), Set.of(day));
        String payload = json.writeValueAsString(new MealDiaryController.ImportRequest(importId, legacy));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(PATH + "/import").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                    .content(payload)).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
                    .andExpect(jsonPath("$.diary.entries.length()").value(2))
                    .andExpect(jsonPath("$.diary.goal").value("LOSS"))
                    .andExpect(jsonPath("$.diary.completeDays").isEmpty());
        }
        save(bearer, 2, MealDiaryValues.empty()).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(3));
        mvc.perform(post(PATH + "/import").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                .content(payload)).andExpect(status().isOk()).andExpect(jsonPath("$.diary.entries").isEmpty());
    }

    @Test
    void rejectsInvalidCompletionAndWithdrawalRemovesDiary() throws Exception {
        var invalid = new MealDiaryValues(MealDiaryValues.Goal.GAIN, Set.of(), List.of(), Set.of(day));
        save(bearer, 0, invalid).andExpect(status().isBadRequest());
        save(bearer, 0, diary("점심")).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/users/me").header("Authorization", bearer)).andExpect(status().isNoContent());
        assertFalse(diaries.existsById(member.getId()));
    }

    private org.springframework.test.web.servlet.ResultActions save(String token, long rev, MealDiaryValues diary) throws Exception {
        return mvc.perform(put(PATH).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new MealDiaryController.SaveRequest(rev, diary))));
    }

    private MealDiaryValues diary(String name) {
        return new MealDiaryValues(MealDiaryValues.Goal.LOSS, Set.of(MealDiaryValues.Food.EGG),
                List.of(new MealDiaryValues.Entry(id, day, MealDiaryValues.Slot.LUNCH, name, 320, 510.5, 21.2)), Set.of(day));
    }

    private UserEntity member() {
        var user = new UserEntity(UUID.randomUUID() + "@example.test", "unused");
        user.verifyEmail();
        return users.save(user);
    }

    private String bearer(UserEntity user) {
        return "Bearer " + tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
    }
}
