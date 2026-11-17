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
        assertCodeError("EMAIL_CODE_EXPIRED", () -> service.signup(new SignupRequest(email, "test-password")));
        assertCodeError("EMAIL_CODE_EXPIRED", () -> verifyCode(code.getVerificationCode()));
    }

    @Test
    void cooldownRoundsUpAndAllowsExactlyAtBoundaryWithDifferentCode() throws Exception {
        send();
        String oldCode = latest().getVerificationCode();
        now.set(now.get().plusSeconds(59).plusMillis(999));
        mvc.perform(post("/api/v1/auth/email/send-code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.code").value("EMAIL_RESEND_TOO_SOON"))
                .andExpect(jsonPath("$.length()").value(3));
        now.set(Instant.parse("2030-01-01T00:01:00Z"));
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
        service.signup(new SignupRequest(email.toUpperCase(Locale.ROOT), "test-password", ticket));
        assertTrue(verifications.findFirstByEmailOrderByIdDesc(email).isEmpty());
        assertTrue(users.findByEmail(email).orElseThrow().getEmailVerified());
        assertNotNull(service.login(new LoginRequest(email.toUpperCase(Locale.ROOT), "test-password")));
        assertCodeError("EMAIL_NOT_VERIFIED", () -> verifyCode(delivered.getFirst()));
    }

    @Test
    void exactLoginForLegacyMixedCaseAccountIsPreserved() {
        String legacyEmail = email.toUpperCase(Locale.ROOT);
        UserEntity legacy = new UserEntity(legacyEmail,
                new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("test-password"));
        legacy.verifyEmail();
        users.saveAndFlush(legacy);
        assertNotNull(service.login(new LoginRequest(legacyEmail, "test-password")));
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
