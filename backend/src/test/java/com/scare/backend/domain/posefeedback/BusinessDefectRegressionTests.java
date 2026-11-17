package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.auth.AuthService;
import com.scare.backend.domain.auth.dto.*;
import com.scare.backend.domain.auth.mail.EmailCodeDelivery;
import com.scare.backend.domain.user.*;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.global.security.JwtPrincipal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Regression coverage for defects found in the 2026-11-16 audit. */
@SpringBootTest(properties = {"pose.evaluation.pilot-enabled=true", "pose.evaluation.scheduler-enabled=false", "spring.jpa.show-sql=false"})
class BusinessDefectRegressionTests {
    @Autowired AuthService auth;
    @Autowired UserRepository users;
    @Autowired EmailVerificationRepository verifications;
    @Autowired ExerciseRecordService records;
    @Autowired PoseEvaluationWorker worker;
    @Autowired PoseEvaluationRepository jobs;
    @Autowired JsonMapper mapper;
    @MockitoBean EmailCodeDelivery mail;
    @MockitoBean PoseAiFeedbackProvider ai;

    @Test void verifiedEmailRequiresTheRequestersOneUseProof() {
        String email = UUID.randomUUID()+"@example.test";
        auth.sendCode(new EmailSendCodeRequest(email));
        String otp = verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow().getVerificationCode();
        var ticket = auth.verifyCode(new EmailVerifyCodeRequest(email, otp)).verificationTicket();
        assertThrows(com.scare.backend.global.error.ApiException.class,
                () -> auth.signup(new SignupRequest(email, "unrelated-client-password")));
        assertThrows(com.scare.backend.global.error.ApiException.class,
                () -> auth.signup(new SignupRequest(email, "unrelated-client-password", "wrong-proof")));
        assertNotNull(auth.signup(new SignupRequest(email, "actual-client-password", ticket)));
        assertNotNull(auth.login(new LoginRequest(email, "actual-client-password")));
        assertThrows(com.scare.backend.global.error.ApiException.class,
                () -> auth.signup(new SignupRequest(email, "actual-client-password", ticket)));
    }

    @Test void wrongVerificationAttemptsLockTheCodeAfterFiveFailures() {
        String email = UUID.randomUUID()+"@example.test";
        auth.sendCode(new EmailSendCodeRequest(email));
        String otp = verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow().getVerificationCode();
        String wrong = otp.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            var failure = assertThrows(com.scare.backend.global.error.ApiException.class,
                    () -> auth.verifyCode(new EmailVerifyCodeRequest(email, wrong)));
            assertEquals(i < 4 ? "EMAIL_INVALID_CODE" : "EMAIL_VERIFICATION_LOCKED", failure.getCode());
        }
        var blocked = assertThrows(com.scare.backend.global.error.ApiException.class,
                () -> auth.verifyCode(new EmailVerifyCodeRequest(email, otp)));
        assertEquals("EMAIL_VERIFICATION_LOCKED", blocked.getCode());
        assertEquals(5, verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow().getFailedAttempts());
    }

    @Test void externalAiFailureRetriesWithBackoffAndStopsAfterThreeAttempts() throws Exception {
        var user = users.saveAndFlush(new UserEntity(UUID.randomUUID()+"@example.test", "unused"));
        ExerciseRecordCreateRequest payload;
        try (var stream = getClass().getResourceAsStream("/posefeedback/squat-2x12-request.json")) {
            payload = mapper.readValue(new String(stream.readAllBytes(), StandardCharsets.UTF_8), ExerciseRecordCreateRequest.class);
        }
        var record = records.create(new JwtPrincipal(user.getId(), user.getEmail(), user.getRole()), UUID.randomUUID().toString(), payload);
        var count = new AtomicInteger();
        when(ai.generate(anyLong(), any(), any())).thenAnswer(invocation -> {
            count.incrementAndGet();
            return new AiPlusFeedback.Result(AiPlusFeedback.State.EXTERNAL_FAILURE, "", List.of());
        });
        worker.process(record.recordId());
        var row = jobs.findById(record.recordId()).orElseThrow();
        assertEquals("RUNNING", row.status);
        assertEquals("EXTERNAL_FAILURE", mapper.readTree(row.aiJson).path("state").asString());
        assertNotNull(row.resultJson);
        assertFalse(jobs.pending(java.time.Instant.now(), PageRequest.of(0, 100)).contains(record.recordId()));
        worker.process(record.recordId());
        assertEquals(1, count.get());
        for (int attempt = 2; attempt <= 3; attempt++) {
            row = jobs.findById(record.recordId()).orElseThrow();
            row.leaseUntil = java.time.Instant.now().minusSeconds(1);
            jobs.saveAndFlush(row);
            worker.process(record.recordId());
        }
        row = jobs.findById(record.recordId()).orElseThrow();
        assertEquals("FAILED", row.status);
        assertEquals(3, count.get());
        assertNotNull(row.resultJson);
        worker.process(record.recordId());
        assertEquals(3, count.get());
    }
}
