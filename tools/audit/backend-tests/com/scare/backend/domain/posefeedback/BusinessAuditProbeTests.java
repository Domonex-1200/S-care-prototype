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

/** Audit reproductions assert the CURRENT undesired behavior, not the desired fixed behavior. */
@SpringBootTest(properties = {"pose.evaluation.pilot-enabled=true", "pose.evaluation.scheduler-enabled=false", "spring.jpa.show-sql=false"})
class BusinessAuditProbeTests {
    @Autowired AuthService auth;
    @Autowired UserRepository users;
    @Autowired EmailVerificationRepository verifications;
    @Autowired ExerciseRecordService records;
    @Autowired PoseEvaluationWorker worker;
    @Autowired PoseEvaluationRepository jobs;
    @Autowired JsonMapper mapper;
    @MockitoBean EmailCodeDelivery mail;
    @MockitoBean PoseAiFeedbackProvider ai;

    @Test void verifiedEmailCanBeConsumedByUnrelatedSignupRequest() {
        String email = UUID.randomUUID()+"@example.test";
        auth.sendCode(new EmailSendCodeRequest(email));
        String otp = verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow().getVerificationCode();
        auth.verifyCode(new EmailVerifyCodeRequest(email, otp));
        // A separate unauthenticated request needs neither OTP nor proof returned by verifyCode.
        var created = auth.signup(new SignupRequest(email, "unrelated-client-password"));
        assertNotNull(created);
        assertNotNull(auth.login(new LoginRequest(email, "unrelated-client-password")));
        System.out.println("AUDIT email verification is global by address; unrelated signup can consume it");
    }

    @Test void wrongVerificationAttemptsHaveNoLockout() {
        String email = UUID.randomUUID()+"@example.test";
        auth.sendCode(new EmailSendCodeRequest(email));
        String otp = verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow().getVerificationCode();
        String wrong = otp.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 20; i++) {
            var failure = assertThrows(com.scare.backend.global.error.ApiException.class,
                    () -> auth.verifyCode(new EmailVerifyCodeRequest(email, wrong)));
            assertEquals("EMAIL_INVALID_CODE", failure.getCode());
        }
        auth.verifyCode(new EmailVerifyCodeRequest(email, otp));
        assertTrue(verifications.findFirstByEmailOrderByIdDesc(email).orElseThrow().getVerified());
        System.out.println("AUDIT 20 incorrect OTP attempts followed by valid code succeeds without lockout");
    }

    @Test void externalAiFailureBecomesTerminalReadyAndIsNotRetried() throws Exception {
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
        assertEquals("READY", row.status);
        assertEquals("EXTERNAL_FAILURE", mapper.readTree(row.aiJson).path("state").asString());
        assertFalse(jobs.pending(java.time.Instant.now(), PageRequest.of(0, 100)).contains(record.recordId()));
        worker.process(record.recordId());
        assertEquals(1, count.get());
        System.out.println("AUDIT AI external failure: evaluation READY, attempt count 1, no retry candidate");
    }
}
