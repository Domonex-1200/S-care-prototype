package com.scare.backend.domain.user;

import com.jayway.jsonpath.JsonPath;
import com.scare.backend.global.security.JwtTokenProvider;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class UserIntegrationTests {
    private static final String PASSWORD = "Current1!";
    private static final String NEW_PASSWORD = "Changed2@";

    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository users;
    @Autowired private RefreshTokenRepository refreshTokens;
    @Autowired private BCryptPasswordEncoder encoder;
    @Autowired private JwtTokenProvider tokens;

    private MockMvc mvc;
    private UserEntity user;
    private String access;
    private static final String MEASUREMENTS = "/api/v1/users/me/body-measurements";

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        user = new UserEntity(UUID.randomUUID() + "@example.com", encoder.encode(PASSWORD));
        user.verifyEmail();
        user.updateProfile("original", Gender.MALE, 180.0, 75.0, LocalDate.of(1990, 1, 2));
        users.saveAndFlush(user);
        access = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
    }

    @Test
    void bodyMeasurementCrudIsPrivateAndImportKeepsExistingDates() throws Exception {
        mvc.perform(get(MEASUREMENTS)).andExpect(status().isUnauthorized());
        authorized(post(MEASUREMENTS).content("{\"date\":\"2025-01-10\",\"weightKg\":72.4}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.weightKg").value(72.4));
        authorized(post(MEASUREMENTS).content("{\"date\":\"2025-01-10\",\"weightKg\":55}"))
                .andExpect(status().isConflict());
        authorized(post(MEASUREMENTS + "/import").content("""
                {"records":[{"date":"2025-01-10","weightKg":60},{"date":"2025-01-12","muscleKg":30.5}]}
                """)).andExpect(status().isNoContent());
        authorized(get(MEASUREMENTS)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].weightKg").value(72.4)).andExpect(jsonPath("$[1].muscleKg").value(30.5));

        var second = users.saveAndFlush(new UserEntity(UUID.randomUUID() + "@example.com", "unused"));
        var secondAccess = tokens.createAccessToken(second.getId(), second.getEmail(), second.getRole());
        mvc.perform(get(MEASUREMENTS).header("Authorization", "Bearer " + secondAccess))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete(MEASUREMENTS + "/2025-01-10").header("Authorization", "Bearer " + secondAccess))
                .andExpect(status().isNoContent());

        authorized(put(MEASUREMENTS + "/2025-01-10").content("{\"date\":\"2025-01-12\",\"weightKg\":71}"))
                .andExpect(status().isConflict());
        authorized(put(MEASUREMENTS + "/2025-01-10").content("{\"date\":\"2025-01-11\",\"bodyFatPercent\":23}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.date").value("2025-01-11"));
        authorized(delete(MEASUREMENTS + "/2025-01-11")).andExpect(status().isNoContent());
        authorized(get(MEASUREMENTS)).andExpect(status().isOk()).andExpect(jsonPath("$[0].date").value("2025-01-12"))
                .andExpect(jsonPath("$[1]").doesNotExist());
        authorized(delete("/api/v1/users/me")).andExpect(status().isNoContent());
        authorized(get(MEASUREMENTS)).andExpect(status().isForbidden());
    }

    @Test
    void invalidMeasurementImportRollsBackTheWholeBatch() throws Exception {
        authorized(post(MEASUREMENTS + "/import").content("""
                {"records":[{"date":"2025-01-11","weightKg":72.4},{"date":"2025-01-12","bodyFatPercent":101}]}
                """)).andExpect(status().isBadRequest());
        authorized(post(MEASUREMENTS).content("{\"date\":\"2025-01-11\"}"))
                .andExpect(status().isBadRequest());
        authorized(get(MEASUREMENTS)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void profileResponseIncludesPersistedAuditTimesAfterUpdate() throws Exception {
        var createdAt = users.findById(user.getId()).orElseThrow().getCreatedAt();
        var result = authorized(patch("/api/v1/users/me").content("{\"nickname\":\"audited\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andReturn();
        UserEntity stored = users.findById(user.getId()).orElseThrow();
        var response = JsonPath.parse(result.getResponse().getContentAsString());
        assertEquals(createdAt, stored.getCreatedAt());
        assertTrue(stored.getUpdatedAt().isAfter(stored.getCreatedAt()));
        assertEquals(stored.getCreatedAt().toInstant(java.time.ZoneOffset.UTC),
                Instant.parse(response.read("$.createdAt", String.class)));
        assertEquals(stored.getUpdatedAt().toInstant(java.time.ZoneOffset.UTC),
                Instant.parse(response.read("$.updatedAt", String.class)));
    }

    @Test
    void patchUpdatesOnlySuppliedProfileFieldsAndReturnsPersistedProfile() throws Exception {
        authorized(patch("/api/v1/users/me").content("""
                {"nickname":"updated","gender":"FEMALE","height":165.5,"weight":60.2,"birthDate":"1995-05-10"}
                """)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId()))
                .andExpect(jsonPath("$.email").value(user.getEmail()))
                .andExpect(jsonPath("$.nickname").value("updated"))
                .andExpect(jsonPath("$.gender").value("FEMALE"))
                .andExpect(jsonPath("$.height").value(165.5))
                .andExpect(jsonPath("$.weight").value(60.2))
                .andExpect(jsonPath("$.birthDate").value("1995-05-10"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.provider").value("LOCAL"))
                .andExpect(jsonPath("$.password").doesNotExist());

        authorized(patch("/api/v1/users/me").content("""
                {"nickname":null,"gender":null,"height":null,"weight":61.0,"birthDate":null}
                """)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("updated"))
                .andExpect(jsonPath("$.gender").value("FEMALE"))
                .andExpect(jsonPath("$.height").value(165.5))
                .andExpect(jsonPath("$.weight").value(61.0))
                .andExpect(jsonPath("$.birthDate").value("1995-05-10"));
        UserEntity stored = users.findById(user.getId()).orElseThrow();
        assertEquals(61.0, stored.getWeight());
        assertEquals(LocalDate.of(1995, 5, 10), stored.getBirthDate());
        authorized(patch("/api/v1/users/me").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("updated"));
    }

    @Test
    void profilePatchUsesPrincipalRatherThanBodyUserId() throws Exception {
        UserEntity other = saveOtherUser();
        authorized(patch("/api/v1/users/me").content(
                "{\"nickname\":\"mine\",\"userId\":" + other.getId() + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(user.getId()));
        assertNull(users.findById(other.getId()).orElseThrow().getNickname());
        assertEquals("mine", users.findById(user.getId()).orElseThrow().getNickname());
    }

    @Test
    void passwordChangeHashesPasswordAndRevokesAllOwnRefreshTokensOnly() throws Exception {
        String first = saveRefresh(user);
        String second = saveRefresh(user);
        UserEntity other = saveOtherUser();
        String otherToken = saveRefresh(other);

        passwordChange(PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent())
                .andExpect(content().string(""));

        String storedPassword = users.findById(user.getId()).orElseThrow().getPassword();
        assertNotEquals(NEW_PASSWORD, storedPassword);
        assertTrue(encoder.matches(NEW_PASSWORD, storedPassword));
        assertFalse(encoder.matches(PASSWORD, storedPassword));
        assertTrue(refreshTokens.findByToken(first).isEmpty());
        assertTrue(refreshTokens.findByToken(second).isEmpty());
        assertTrue(refreshTokens.findByToken(otherToken).isPresent());
        reissue(first).andExpect(status().isUnauthorized());
        reissue(second).andExpect(status().isUnauthorized());
        login(PASSWORD).andExpect(status().isUnauthorized());
        login(NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongCurrentPasswordLeavesPasswordAndRefreshTokensUnchanged() throws Exception {
        String refresh = saveRefresh(user);
        String hash = user.getPassword();
        passwordChange("Wrong1!", NEW_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));
        assertEquals(hash, users.findById(user.getId()).orElseThrow().getPassword());
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
    }

    @Test
    void unchangedPasswordReturnsRequestedMessageWithoutRevokingTokens() throws Exception {
        String refresh = saveRefresh(user);
        passwordChange(PASSWORD, PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_UNCHANGED"))
                .andExpect(jsonPath("$.message").value("이전 비밀번호와 동일합니다"));
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
        assertEquals(user.getPassword(), users.findById(user.getId()).orElseThrow().getPassword());
    }

    @Test
    void invalidNewPasswordFormatsAndMissingFieldsAreRejectedWithoutSideEffects() throws Exception {
        String refresh = saveRefresh(user);
        for (String invalid : new String[] {"Ab1!", "Abcdefghijklmnopqrstu1!", "lowercase1!",
                "UPPERCASE1!", "NoDigits!", "NoSpecial1", "Has space1!"}) {
            passwordChange(PASSWORD, invalid).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        for (String body : new String[] {"{}", "{\"currentPassword\":null,\"newPassword\":\"Changed2@\"}",
                "{\"currentPassword\":\" \",\"newPassword\":\"Changed2@\"}",
                "{\"currentPassword\":\"Current1!\",\"newPassword\":null}",
                "{\"currentPassword\":\"Current1!\",\"newPassword\":\" \"}"}) {
            authorized(patch("/api/v1/users/me/password").content(body)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        assertEquals(user.getPassword(), users.findById(user.getId()).orElseThrow().getPassword());
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
    }

    @Test
    void newPasswordAcceptsEightAndTwentyCharacterBoundaries() throws Exception {
        passwordChange(PASSWORD, "Abcdef1!").andExpect(status().isNoContent());
        String twentyCharacters = "Abcdefghijklmnopqr1!";
        assertEquals(20, twentyCharacters.length());
        passwordChange("Abcdef1!", twentyCharacters).andExpect(status().isNoContent());
    }

    @Test
    void socialAccountWithoutPasswordCannotChangePassword() throws Exception {
        UserEntity social = new UserEntity(UUID.randomUUID() + "@example.com", null,
                UserStatus.ACTIVE, Provider.GOOGLE, UUID.randomUUID().toString());
        users.saveAndFlush(social);
        access = tokens.createAccessToken(social.getId(), social.getEmail(), social.getRole());
        String refresh = saveRefresh(social);
        passwordChange(PASSWORD, NEW_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));
        assertNull(users.findById(social.getId()).orElseThrow().getPassword());
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
    }

    @Test
    void oversizedCurrentPasswordReturnsBadRequest() throws Exception {
        passwordChange("a".repeat(73), NEW_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));
    }

    @Test
    void withdrawalSoftDeletesUserRevokesAllOwnTokensAndBlocksFurtherUserAccess() throws Exception {
        String first = saveRefresh(user);
        String second = saveRefresh(user);
        UserEntity other = saveOtherUser();
        String otherToken = saveRefresh(other);

        authorized(delete("/api/v1/users/me")).andExpect(status().isNoContent())
                .andExpect(content().string(""));
        UserEntity stored = users.findById(user.getId()).orElseThrow();
        assertEquals(UserStatus.WITHDRAWN, stored.getStatus());
        assertEquals(user.getEmail(), stored.getEmail());
        assertTrue(refreshTokens.findByToken(first).isEmpty());
        assertTrue(refreshTokens.findByToken(second).isEmpty());
        assertTrue(refreshTokens.findByToken(otherToken).isPresent());
        assertEquals(UserStatus.ACTIVE, users.findById(other.getId()).orElseThrow().getStatus());
        login(PASSWORD).andExpect(status().isForbidden());
        reissue(first).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_TOKEN"));
        reissue(second).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_TOKEN"));
        authorized(get("/api/v1/users/me")).andExpect(status().isForbidden());
        authorized(patch("/api/v1/users/me").content("{\"nickname\":\"changed\"}"))
                .andExpect(status().isForbidden());
        passwordChange(PASSWORD, NEW_PASSWORD).andExpect(status().isForbidden());
        authorized(delete("/api/v1/users/me")).andExpect(status().isForbidden());
    }

    @Test
    void userApisRequireAuthenticationAndRejectDeletedIdentities() throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                patch("/api/v1/users/me").content("{}"),
                patch("/api/v1/users/me/password").content("{}"), delete("/api/v1/users/me")}) {
            mvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        }
        access = tokens.createAccessToken(Long.MAX_VALUE, "missing@example.com", Role.ROLE_USER);
        authorized(patch("/api/v1/users/me").content("{}")).andExpect(status().isUnauthorized());
        passwordChange(PASSWORD, NEW_PASSWORD).andExpect(status().isUnauthorized());
        authorized(delete("/api/v1/users/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void malformedProfileValuesReturnValidationErrors() throws Exception {
        for (String body : new String[] {"{", "{\"gender\":\"UNKNOWN\"}", "{\"birthDate\":\"invalid\"}",
                "{\"nickname\":\"" + "a".repeat(256) + "\"}"}) {
            authorized(patch("/api/v1/users/me").content(body)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        assertEquals("original", users.findById(user.getId()).orElseThrow().getNickname());
    }

    @Test
    void swaggerDocumentsAllUserOperationsAndHidesPrincipal() throws Exception {
        var result = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
        var document = JsonPath.parse(result.getResponse().getContentAsString());
        for (String operation : new String[] {"['/api/v1/users/me'].get", "['/api/v1/users/me'].patch",
                "['/api/v1/users/me/password'].patch", "['/api/v1/users/me'].delete"}) {
            assertNotNull(document.read("$.paths" + operation + ".summary"));
            assertNotNull(document.read("$.paths" + operation + ".responses['401']"));
            assertNotNull(document.read("$.paths" + operation + ".responses['403']"));
            assertNull(document.read("$.paths" + operation, java.util.Map.class).get("parameters"));
        }
        assertNotNull(document.read("$.paths['/api/v1/users/me'].patch.responses['200']"));
        assertNotNull(document.read("$.paths['/api/v1/users/me'].patch.responses['400']"));
        assertNotNull(document.read("$.paths['/api/v1/users/me/password'].patch.responses['204']"));
        assertNotNull(document.read("$.paths['/api/v1/users/me/password'].patch.responses['400']"));
        assertNotNull(document.read("$.paths['/api/v1/users/me'].delete.responses['204']"));
    }

    private ResultActions authorized(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + access).contentType(MediaType.APPLICATION_JSON));
    }

    private ResultActions passwordChange(String currentPassword, String newPassword) throws Exception {
        return authorized(patch("/api/v1/users/me/password")
                .content("{\"currentPassword\":\"" + currentPassword + "\",\"newPassword\":\"" + newPassword + "\"}"));
    }

    private UserEntity saveOtherUser() {
        return users.saveAndFlush(new UserEntity(UUID.randomUUID() + "@example.com", encoder.encode(PASSWORD)));
    }

    private String saveRefresh(UserEntity owner) {
        String token = tokens.createRefreshToken(owner.getId());
        refreshTokens.saveAndFlush(new RefreshTokenEntity(owner.getId(), token, Instant.now().plusSeconds(3600)));
        return token;
    }

    private ResultActions reissue(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/reissue").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + token + "\"}"));
    }

    private ResultActions login(String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + user.getEmail() + "\",\"password\":\"" + password + "\"}"));
    }
}
