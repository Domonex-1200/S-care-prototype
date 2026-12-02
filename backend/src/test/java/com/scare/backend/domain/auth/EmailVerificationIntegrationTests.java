package com.scare.backend.domain.auth;

import com.scare.backend.domain.auth.dto.*;
import com.scare.backend.domain.auth.mail.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.http.MediaType;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Explicit demo delivery, real repositories/transactions, and a controllable server clock.
@SpringBootTest(properties = {
        "scare.email-verification.resend-cooldown-enabled=true",
        "spring.jpa.show-sql=false"
})
class EmailVerificationIntegrationTests {
    @Autowired AuthService service;
    @Autowired PasswordRecoveryService recovery;
    @Autowired EmailVerificationTransactions transactions;
    @Autowired EmailVerificationProperties policy;
    @Autowired WebApplicationContext context;
    @MockitoSpyBean EmailVerificationRepository verifications;
    @Autowired UserRepository users;
    @MockitoBean Clock clock;
    @MockitoBean EmailCodeDelivery delivery;
    private final AtomicReference<Instant> now = new AtomicReference<>();
    private String email;
    private String ticket;
    private final List<String> delivered = new CopyOnWriteArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        email = UUID.randomUUID() + "@example.com";
        now.set(Instant.parse("2030-01-01T00:00:00Z"));
        when(clock.instant()).thenAnswer(invocation -> now.get());
        doAnswer(invocation -> { delivered.add(invocation.getArgument(1)); return null; })
                .when(delivery).send(any(), any(), any());
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void exactExpiryIsRejectedButJustBeforeExpiryWorksAndCodeIsSingleUse() {
        send();
        var code = latest();
        now.set(code.getExpiryDate().minusNanos(1));
        verifyCode(code.getVerificationCode());
        assertCodeError("EMAIL_INVALID_CODE", () -> verifyCode(code.getVerificationCode()));
        now.set(code.getExpiryDate());
        assertCodeError("EMAIL_CODE_EXPIRED", () -> service.signup(new SignupRequest(email, "Test-password1!")));
        assertCodeError("EMAIL_CODE_EXPIRED", () -> verifyCode(code.getVerificationCode()));
    }

    @Test
    void cooldownRoundsUpAndAllowsExactlyAtBoundaryWithDifferentCode() throws Exception {
        send();
        String oldCode = latest().getVerificationCode();
        now.set(now.get().plusSeconds(29).plusMillis(999));
        mvc.perform(post("/api/v1/auth/email/send-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.code").value("EMAIL_RESEND_TOO_SOON"))
                .andExpect(jsonPath("$.length()").value(3));
        now.set(Instant.parse("2030-01-01T00:00:30Z"));
        send();
        var next = latest();
        assertNotEquals(oldCode, next.getVerificationCode());
        assertEquals(now.get().plus(policy.codeLifetime()), next.getExpiryDate());
        assertCodeError("EMAIL_INVALID_CODE", () -> verifyCode(oldCode));
        verifyCode(next.getVerificationCode());
        assertEquals(2, delivered.size());
    }

    @Test
    void signupConsumesAllHistoryAndNormalizesEmailAcrossAllAuthSteps() {
        service.sendCode(new EmailSendCodeRequest("  " + email.toUpperCase(Locale.ROOT) + "  "));
        verifyCode(latest().getVerificationCode());
        service.signup(new SignupRequest(email.toUpperCase(Locale.ROOT), "Test-password1!", ticket));
        assertTrue(verifications.findFirstByEmailOrderByIdDesc(email).isEmpty());
        assertTrue(users.findByEmail(email).orElseThrow().getEmailVerified());
        assertNotNull(service.login(new LoginRequest(email.toUpperCase(Locale.ROOT), "Test-password1!")));
        assertCodeError("USER_ALREADY_EXISTS", () -> verifyCode(delivered.getFirst()));
    }

    @Test
    void exactLoginForLegacyMixedCaseAccountIsPreserved() {
        String legacyEmail = email.toUpperCase(Locale.ROOT);
        UserEntity legacy = new UserEntity(legacyEmail,
                new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("test-password"));
        legacy.verifyEmail();
        users.saveAndFlush(legacy);
        assertNotNull(service.login(new LoginRequest(legacyEmail, "test-password")));
        assertCodeError("USER_ALREADY_EXISTS", this::send);
        assertCodeError("USER_ALREADY_EXISTS", () -> verifyCode("123456"));
        assertCodeError("USER_ALREADY_EXISTS", () -> service.signup(new SignupRequest(email, "Test-password1!")));
        assertTrue(delivered.isEmpty());
        assertTrue(verifications.findFirstByEmailOrderByIdDesc(email).isEmpty());
    }

    @Test
    void recoveryUsesSameResponseForUnknownEmailAndConsumesLatestCodeOnlyOnce() throws Exception {
        var user = new UserEntity(email, new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("Old!12345"));
        user.verifyEmail();
        users.saveAndFlush(user);
        var token = service.login(new LoginRequest(email, "Old!12345"));
        var received = new LinkedBlockingQueue<String>();
        doAnswer(invocation -> { received.add(invocation.getArgument(1)); return null; })
                .when(delivery).sendPasswordRecovery(eq(email), any(), eq(Duration.ofMinutes(5)));
        mvc.perform(post("/api/v1/auth/password-recovery/send-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isNoContent()).andExpect(content().string(""))
                .andExpect(header().string("X-Resend-Cooldown-Seconds", "30"))
                .andExpect(header().string("X-Code-Lifetime-Seconds", "300"));
        String old = received.poll(5, TimeUnit.SECONDS);
        assertNotNull(old);
        mvc.perform(post("/api/v1/auth/password-recovery/send-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"unknown-" + email + "\"}"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertCodeError("EMAIL_RESEND_TOO_SOON", () -> recovery.request(email));
        now.set(now.get().plusSeconds(29));
        assertCodeError("EMAIL_RESEND_TOO_SOON", () -> recovery.request(email));
        now.set(now.get().plusSeconds(1));
        recovery.request(email);
        String code = received.poll(5, TimeUnit.SECONDS);
        assertNotNull(code);
        assertNotEquals(old, code);
        assertCodeError("EMAIL_INVALID_CODE", () -> recovery.verify(email, old));
        mvc.perform(post("/api/v1/auth/password-recovery/verify-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}"))
                .andExpect(status().isNoContent());
        assertNotNull(service.login(new LoginRequest(email, "Old!12345")));
        assertCodeError("PASSWORD_UNCHANGED", () -> recovery.reset(email, code, "Old!12345"));
        assertNotNull(service.login(new LoginRequest(email, "Old!12345")));
        recovery.reset(email, code, "New!12345");
        assertCodeError("EMAIL_INVALID_CODE", () -> recovery.reset(email, code, "Again!123"));
        assertCodeError("AUTH_INVALID_CREDENTIALS", () -> service.login(new LoginRequest(email, "Old!12345")));
        assertCodeError("AUTH_INVALID_TOKEN", () -> service.reissue(new RefreshTokenRequest(token.refreshToken())));
        assertNotNull(service.login(new LoginRequest(email, "New!12345")));
    }

    @Test
    void smtpFailureLeavesNoCodeAndImmediateRetrySucceeds() throws Exception {
        doThrow(new ApiException(ErrorCode.EMAIL_DELIVERY_FAILED)).when(delivery).send(any(), any(), any());
        mvc.perform(post("/api/v1/auth/email/send-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("EMAIL_DELIVERY_FAILED"))
                .andExpect(jsonPath("$.length()").value(3));
        assertTrue(verifications.findFirstByEmailOrderByIdDesc(email).isEmpty());
        doNothing().when(delivery).send(any(), any(), any());
        send();
        verifyCode(latest().getVerificationCode());
    }

    @Test
    void failedResendPreservesPreviousValidCodeAndCooldownAndCanRetry() {
        send();
        Long previousId = latest().getId();
        String previousCode = latest().getVerificationCode();
        now.set(now.get().plusSeconds(60));
        doThrow(new ApiException(ErrorCode.EMAIL_DELIVERY_FAILED)).when(delivery).send(any(), any(), any());
        assertCodeError("EMAIL_DELIVERY_FAILED", this::send);
        assertEquals(previousId, latest().getId());
        verifyCode(previousCode);
        doNothing().when(delivery).send(any(), any(), any());
        send();
        assertNotEquals(previousId, latest().getId());
        assertFalse(latest().getVerified());
    }

    @Test
    void databaseFailureAfterDeliveryRollsBackAndKeepsOldCode() {
        send();
        var previous = latest();
        now.set(now.get().plusSeconds(60));
        doThrow(new IllegalStateException("Simulated persistence failure"))
                .when(verifications).saveAndFlush(any(EmailVerificationEntity.class));
        assertThrows(IllegalStateException.class, this::send);
        assertEquals(previous.getId(), latest().getId());
        verifyCode(previous.getVerificationCode());
    }

    @Test
    void simultaneousFirstRequestsSendExactlyOneCode() throws Exception {
        raceSends();
        assertEquals(1, delivered.size());
        assertEquals(delivered.getFirst(), latest().getVerificationCode());
    }

    @Test
    void simultaneousResendsSendExactlyOneNewCode() throws Exception {
        send();
        now.set(now.get().plusSeconds(60));
        raceSends();
        assertEquals(2, delivered.size());
        assertEquals(delivered.getLast(), latest().getVerificationCode());
    }

    @Test
    void simultaneousVerificationConsumesCodeOnce() throws Exception {
        send();
        String code = latest().getVerificationCode();
        race(() -> verifyCode(code), "EMAIL_INVALID_CODE");
        assertTrue(latest().getVerified());
    }

    private void raceSends() throws Exception { race(this::send, "EMAIL_RESEND_TOO_SOON"); }

    private void race(Runnable operation, String expectedFailure) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> request = () -> {
            ready.countDown();
            assertTrue(start.await(5, TimeUnit.SECONDS));
            try { operation.run(); return true; }
            catch (ApiException exception) { assertEquals(expectedFailure, exception.getCode()); return false; }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(request);
            var second = executor.submit(request);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertNotEquals(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        } finally { start.countDown(); }
    }

    private void send() { service.sendCode(new EmailSendCodeRequest(email)); }
    private void verifyCode(String code) { ticket = service.verifyCode(new EmailVerifyCodeRequest(email, code)).verificationTicket(); }
    private EmailVerificationEntity latest() {
        return verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow();
    }
    private void assertCodeError(String expected, Runnable action) {
        assertEquals(expected, assertThrows(ApiException.class, action::run).getCode());
    }
}
