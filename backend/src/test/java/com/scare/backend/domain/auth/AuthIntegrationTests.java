package com.scare.backend.domain.auth;

import com.jayway.jsonpath.JsonPath;
import com.scare.backend.domain.auth.dto.RefreshTokenRequest;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.security.JwtTokenProvider;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class AuthIntegrationTests {
    @Autowired private WebApplicationContext context;
    @Autowired private EmailVerificationRepository verifications;
    @Autowired private UserRepository users;
    @Autowired private RefreshTokenRepository refreshTokens;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private AuthService service;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private GoogleIdentityVerifier google;
    private MockMvc mvc;
    private String email;
    private String ticket;
    private static final String PASSWORD = "Test-password1!";

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        email = UUID.randomUUID() + "@example.com";
    }

    @Test
    void completeAuthFlowRotatesAndRevokesRefreshTokens() throws Exception {
        signup();
        UserEntity user = users.findByEmail(email).orElseThrow();
        assertTrue(user.getEmailVerified());
        assertEquals(UserStatus.ACTIVE, user.getStatus());
        assertEquals(Provider.LOCAL, user.getProvider());
        assertNotEquals(PASSWORD, user.getPassword());
        MvcResult login = postJson("/login", credentials()).andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer")).andReturn();
        String access = field(login, "accessToken");
        String refresh = field(login, "refreshToken");
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("ROLE_USER"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.provider").value("LOCAL"))
                .andExpect(jsonPath("$.createdAt").exists()).andExpect(jsonPath("$.password").doesNotExist());
        MvcResult reissued = postJson("/reissue", tokenBody(refresh)).andExpect(status().isOk()).andReturn();
        String rotated = field(reissued, "refreshToken");
        assertNotEquals(refresh, rotated);
        assertTrue(refreshTokens.findByToken(refresh).isEmpty());
        postJson("/reissue", tokenBody(refresh)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_TOKEN"));
        postJson("/logout", tokenBody(rotated)).andExpect(status().isNoContent());
        postJson("/reissue", tokenBody(rotated)).andExpect(status().isUnauthorized());
        postJson("/logout", tokenBody(rotated)).andExpect(status().isNoContent());
    }

    @Test
    void googleLoginNeverAutoLinksAndLinkedUserKeepsLocalCredentials() throws Exception {
        signup();
        var original = users.findByEmail(email).orElseThrow();
        var subject = UUID.randomUUID().toString();
        org.mockito.Mockito.when(google.verify("verified-local"))
                .thenReturn(new GoogleIdentityVerifier.Identity(subject, email, false));
        org.mockito.Mockito.when(google.verify("wrong-email"))
                .thenReturn(new GoogleIdentityVerifier.Identity(subject, "other@gmail.com", true));
        var body = "{\"idToken\":\"verified-local\"}";
        postJson("/google", body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GOOGLE_LINK_REQUIRED"));
        mvc.perform(post("/api/v1/users/me/google").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        String access = field(postJson("/login", credentials()).andExpect(status().isOk()).andReturn(), "accessToken");
        mvc.perform(post("/api/v1/users/me/google").header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"wrong-email\"}"))
                .andExpect(status().isConflict());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/v1/users/me/google").header("Authorization", "Bearer " + access)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.provider").value("GOOGLE"));
        }
        String googleAccess = field(postJson("/google", body).andExpect(status().isOk()).andReturn(), "accessToken");
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + googleAccess))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(original.getId()));
        assertEquals(original.getPassword(), users.findByEmail(email).orElseThrow().getPassword());
        postJson("/login", credentials()).andExpect(status().isOk());
    }

    @Test
    void googleSignupUsesSubjectAndWithdrawnAccountCannotSignBackIn() throws Exception {
        String gmail = UUID.randomUUID() + "@gmail.com";
        var subject = UUID.randomUUID().toString();
        org.mockito.Mockito.when(google.verify("verified-new"))
                .thenReturn(new GoogleIdentityVerifier.Identity(subject, gmail, true));
        org.mockito.Mockito.when(google.verify("external-email"))
                .thenReturn(new GoogleIdentityVerifier.Identity(UUID.randomUUID().toString(), email, false));
        org.mockito.Mockito.when(google.verify("bad-token"))
                .thenThrow(new com.scare.backend.global.error.ApiException(
                        com.scare.backend.global.error.ErrorCode.AUTH_INVALID_TOKEN));
        postJson("/google", "{\"idToken\":\"external-email\"}").andExpect(status().isBadRequest());
        postJson("/google", "{\"idToken\":\"bad-token\"}").andExpect(status().isUnauthorized());
        String body = "{\"idToken\":\"verified-new\"}";
        String access = field(postJson("/google", body).andExpect(status().isOk()).andReturn(), "accessToken");
        var user = users.findByEmail(gmail).orElseThrow();
        assertNull(user.getPassword());
        assertTrue(user.getEmailVerified());
        assertEquals(subject, user.getProviderId());
        mvc.perform(delete("/api/v1/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isNoContent());
        postJson("/google", body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USER_WITHDRAWN"));
    }

    @Test
    void rememberedRefreshCanRotateButKeepsTheOriginalSevenDayDeadline() throws Exception {
        signup();
        var standard = postJson("/login", credentials()).andExpect(status().isOk()).andReturn();
        var standardClaims = tokens.parseRefreshToken(field(standard, "refreshToken"));
        assertEquals(1800L, standardClaims.getExpiration().toInstant().getEpochSecond()
                - standardClaims.getIssuedAt().toInstant().getEpochSecond());
        var remembered = postJson("/login", credentials().replace("}", ",\"rememberSession\":true}"))
                .andExpect(status().isOk()).andReturn();
        String refresh = field(remembered, "refreshToken");
        var claims = tokens.parseRefreshToken(refresh);
        long seconds = claims.getExpiration().toInstant().getEpochSecond() - claims.getIssuedAt().toInstant().getEpochSecond();
        assertTrue(seconds >= 604799 && seconds <= 604800);
        var rotated = postJson("/reissue", tokenBody(refresh)).andExpect(status().isOk()).andReturn();
        String next = field(rotated, "refreshToken");
        assertNotEquals(refresh, next);
        assertEquals(claims.getExpiration(), tokens.parseRefreshToken(next).getExpiration());
        postJson("/logout", tokenBody(next)).andExpect(status().isNoContent());
        postJson("/reissue", tokenBody(next)).andExpect(status().isUnauthorized());
    }

    @Test
    void unverifiedEmailsDuplicatesAndWrongPasswordsReturnStandardErrors() throws Exception {
        postJson("/signup", credentials()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
        signup();
        postJson("/email/send-code", "{\"email\":\"" + email + "\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_ALREADY_EXISTS"));
        postJson("/email/verify-code", codeBody("123456")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_ALREADY_EXISTS"));
        postJson("/signup", credentials()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_ALREADY_EXISTS"));
        postJson("/login", "{\"email\":\"" + email + "\",\"password\":\"wrong\"}")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").exists()).andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void latestCodeWinsAndExpiredCodesCannotVerifyOrSignup() throws Exception {
        verifications.save(new EmailVerificationEntity(email, "123456", Instant.now().plusSeconds(300)));
        postJson("/email/send-code", "{\"email\":\"" + email + "\"}").andExpect(status().isNoContent());
        String latest = verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow().getVerificationCode();
        assertTrue(latest.matches("[0-9]{6}"));
        String wrong = latest.equals("000000") ? "000001" : "000000";
        postJson("/email/verify-code", codeBody(wrong)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_INVALID_CODE"));
        var expired = new EmailVerificationEntity(email, "123456", Instant.now().minusSeconds(1));
        expired.verify();
        verifications.save(expired);
        postJson("/email/verify-code", codeBody("123456")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_CODE_EXPIRED"));
        postJson("/signup", credentials()).andExpect(status().isBadRequest());
    }

    @Test
    void invalidExpiredAndWrongTypeTokensAreRejected() throws Exception {
        signup();
        Long id = users.findByEmail(email).orElseThrow().getId();
        String refresh = tokens.createRefreshToken(id);
        refreshTokens.save(new RefreshTokenEntity(id, refresh, Instant.now().minusSeconds(1)));
        postJson("/reissue", tokenBody(refresh)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_TOKEN_EXPIRED"));
        postJson("/reissue", tokenBody(new JwtTokenProvider("").createRefreshToken(id)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_INVALID_TOKEN"));
        postJson("/reissue", tokenBody(tokens.createAccessToken(id, email, Role.ROLE_USER)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_INVALID_TOKEN"));
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
    }

    @Test
    void malformedAndMissingFieldsReturnValidationErrors() throws Exception {
        postJson("/signup", "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.length()").value(3));
        postJson("/login", "{").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Request validation failed."))
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void simultaneousRotationAllowsOnlyOneSuccess() throws Exception {
        signup();
        String refresh = field(postJson("/login", credentials()).andReturn(), "refreshToken");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> rotate = () -> {
            ready.countDown();
            start.await();
            try {
                service.reissue(new RefreshTokenRequest(refresh));
                return true;
            } catch (com.scare.backend.global.error.ApiException exception) {
                return false;
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(rotate);
            var second = executor.submit(rotate);
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            assertNotEquals(first.get(10, java.util.concurrent.TimeUnit.SECONDS),
                    second.get(10, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            start.countDown();
        }
    }

    @Test
    void withdrawnUsersCannotLoginOrReissueTokens() throws Exception {
        signup();
        String refresh = field(postJson("/login", credentials()).andReturn(), "refreshToken");
        UserEntity user = users.findByEmail(email).orElseThrow();
        user.withdraw();
        users.saveAndFlush(user);

        postJson("/login", credentials()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USER_WITHDRAWN"));
        postJson("/reissue", tokenBody(refresh)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USER_WITHDRAWN"));
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
        assertEquals(1, refreshTokens.findAll().stream().filter(token -> token.getUserId().equals(user.getId())).count());
    }

    @Test
    void passwordlessSocialAccountCannotUsePasswordLogin() throws Exception {
        UserEntity user = new UserEntity(email, null, UserStatus.ACTIVE, Provider.KAKAO, UUID.randomUUID().toString());
        user.verifyEmail();
        users.saveAndFlush(user);

        postJson("/login", credentials()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"));
    }

    @Test
    void signupRequiresPasswordEvenWhenServiceIsCalledDirectly() {
        for (String password : new String[] {null, "", "   "}) {
            var exception = assertThrows(com.scare.backend.global.error.ApiException.class,
                    () -> service.signup(new com.scare.backend.domain.auth.dto.SignupRequest(email, password)));
            assertEquals(org.springframework.http.HttpStatus.BAD_REQUEST, exception.getStatus());
            assertEquals("VALIDATION_ERROR", exception.getCode());
        }
        assertFalse(users.existsByEmail(email));
    }

    @Test
    void verifiedSignupRejectsWeakPasswordsAndAcceptsTheSixCharacterBoundary() throws Exception {
        var code = verifications.saveAndFlush(new EmailVerificationEntity(email, "123456", Instant.now().plusSeconds(300)));
        ticket = field(postJson("/email/verify-code", codeBody(code.getVerificationCode()))
                .andExpect(status().isOk()).andReturn(), "verificationTicket");
        for (String weak : new String[] {"123456789", "A23456", "a2345!", "ABCDEF!", "A1!bc"}) {
            postJson("/signup", credentials().replace(PASSWORD, weak)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
            assertFalse(users.existsByEmailIgnoreCase(email));
        }
        postJson("/signup", credentials().replace(PASSWORD, "A1!bcd")).andExpect(status().isCreated());
        postJson("/login", credentials().replace(PASSWORD, "A1!bcd")).andExpect(status().isOk());
    }

    @Test
    void profileFieldsPersistAndAppearInResponse() throws Exception {
        signup();
        UserEntity user = users.findByEmail(email).orElseThrow();
        user.updateProfile("athlete", Gender.NONE, 175.5, 70.2, java.time.LocalDate.of(1995, 5, 10));
        users.saveAndFlush(user);
        user = users.findByEmail(email).orElseThrow();
        user.updateProfile(null, null, null, 68.0, null);
        users.saveAndFlush(user);
        String access = field(postJson("/login", credentials()).andReturn(), "accessToken");

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("athlete"))
                .andExpect(jsonPath("$.gender").value("NONE"))
                .andExpect(jsonPath("$.height").value(175.5))
                .andExpect(jsonPath("$.weight").value(68.0))
                .andExpect(jsonPath("$.birthDate").value("1995-05-10"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.providerId").doesNotExist());
    }

    @Test
    void socialIdentityIsUniqueWithinProviderAndNullIdsAllowLocalAccounts() {
        String providerId = UUID.randomUUID().toString();
        users.saveAndFlush(new UserEntity(email, null, UserStatus.ACTIVE, Provider.KAKAO, providerId));
        users.saveAndFlush(new UserEntity(UUID.randomUUID() + "@example.com", null,
                UserStatus.ACTIVE, Provider.GOOGLE, providerId));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> users.saveAndFlush(new UserEntity(UUID.randomUUID() + "@example.com", null,
                        UserStatus.ACTIVE, Provider.KAKAO, providerId)));
        users.saveAndFlush(new UserEntity(UUID.randomUUID() + "@example.com", "encoded"));
        users.saveAndFlush(new UserEntity(UUID.randomUUID() + "@example.com", "encoded"));
    }

    @Test
    void changedPasswordReplacesOldLoginCredential() throws Exception {
        signup();
        UserEntity user = users.findByEmail(email).orElseThrow();
        user.changePassword(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("new-password"));
        users.saveAndFlush(user);

        postJson("/login", credentials()).andExpect(status().isUnauthorized());
        postJson("/login", "{\"email\":\"" + email + "\",\"password\":\"new-password\"}")
                .andExpect(status().isOk());
    }

    private void signup() throws Exception {
        postJson("/email/send-code", "{\"email\":\"" + email + "\"}").andExpect(status().isNoContent());
        var verification = verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow();
        ticket = field(postJson("/email/verify-code", codeBody(verification.getVerificationCode())).andExpect(status().isOk()).andReturn(), "verificationTicket");
        postJson("/signup", credentials()).andExpect(status().isCreated());
    }
    private org.springframework.test.web.servlet.ResultActions postJson(String path, String body) throws Exception {
        return mvc.perform(post("/api/v1/auth" + path).contentType(MediaType.APPLICATION_JSON).content(body));
    }
    private String credentials() {
        return "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"verificationTicket\":\"" + (ticket == null ? "" : ticket) + "\"}";
    }
    private String codeBody(String code) {
        return "{\"email\":\"" + email + "\",\"verificationCode\":\"" + code + "\"}";
    }
    private String tokenBody(String token) { return "{\"refreshToken\":\"" + token + "\"}"; }
    private String field(MvcResult result, String field) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$." + field);
    }
}
