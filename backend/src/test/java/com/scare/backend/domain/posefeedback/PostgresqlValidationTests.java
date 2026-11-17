package com.scare.backend.domain.posefeedback;

import com.scare.backend.BackendApplication;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.security.JwtPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in only; never creates/drops schema. Does not claim pose evaluation persistence. */
@EnabledIfEnvironmentVariable(named = "SCARE_PG_VERIFY", matches = "true")
class PostgresqlValidationTests {
    private ConfigurableApplicationContext start() {
        assertEquals("jdbc:postgresql://localhost:5433/scare_db", System.getenv("DB_URL"));
        return new SpringApplicationBuilder(BackendApplication.class).run("--spring.profiles.active=postgresql",
                "--spring.jpa.hibernate.ddl-auto=validate", "--server.port=0", "--logging.level.root=WARN");
    }
    @Test void existingRecordSurvivesRestartOnV1AndRetryKeepsId() {
        String candidate = "pose-pilot-check-" + UUID.randomUUID();
        Long userId = null; Long recordId = null;
        var request = new ExerciseRecordCreateRequest(ExerciseType.SQUAT, Instant.parse("2026-11-13T01:00:00Z"),
                Instant.parse("2026-11-13T01:00:10Z"), 10000L, 1, null, null, List.of());
        try {
            try (var first = start()) {
                var user = first.getBean(UserRepository.class).saveAndFlush(new UserEntity(candidate + "@example.com", "unused"));
                userId = user.getId();
                var principal = new JwtPrincipal(userId, user.getEmail(), user.getRole());
                var service = first.getBean(ExerciseRecordService.class);
                recordId = service.create(principal, candidate, request).recordId();
                assertEquals(recordId, service.create(principal, candidate, request).recordId());
                assertEquals(recordId, service.detail(principal, recordId).recordId());
            }
            try (var second = start()) {
                var user = second.getBean(UserRepository.class).findById(userId).orElseThrow();
                var principal = new JwtPrincipal(userId, user.getEmail(), user.getRole());
                var service = second.getBean(ExerciseRecordService.class);
                assertEquals(recordId, service.create(principal, candidate, request).recordId());
                assertEquals(recordId, service.detail(principal, recordId).recordId());
                assertEquals(1, service.list(principal, 0, 20).totalElements());
            }
        } finally {
            if (userId != null) try (var cleanup = start()) {
                if (recordId != null) cleanup.getBean(ExerciseRecordRepository.class).deleteById(recordId);
                cleanup.getBean(UserRepository.class).deleteById(userId);
            }
        }
    }
}
