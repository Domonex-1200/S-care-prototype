package com.scare.backend.domain.exerciserecord;

import com.scare.backend.BackendApplication;
import com.scare.backend.domain.exerciserecord.dto.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.security.JwtPrincipal;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Local file-H2 restart evidence only, not MySQL/PostgreSQL or a multi-server test. */
class RecordSaveLifecycleRestartTests {
    @TempDir Path directory;

    ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(BackendApplication.class).run(
                "--spring.profiles.active=h2", "--server.port=0",
                "--spring.datasource.url=jdbc:h2:file:"+directory.resolve("lifecycle").toAbsolutePath(),
                "--spring.jpa.hibernate.ddl-auto=update", "--spring.jpa.show-sql=false",
                "--logging.level.root=WARN");
    }

    @Test void savedAndClosedResultsSurviveApplicationAndDatabaseReopen() {
        JwtPrincipal principal;
        Long recordId;
        RecordSaveCandidateResponse closed;
        ExerciseRecordCreateRequest request;
        try (var first = start()) {
            var user = first.getBean(UserRepository.class).saveAndFlush(new UserEntity("restart@example.com", "unused"));
            principal = new JwtPrincipal(user.getId(), user.getEmail(), user.getRole());
            request = first.getBean(JsonMapper.class).readValue(ExerciseRecordIntegrationTests.BODY, ExerciseRecordCreateRequest.class);
            var service = first.getBean(ExerciseRecordService.class);
            recordId = service.create(principal, "saved", request).recordId();
            closed = service.discard(principal, "closed");
        }
        try (var second = start()) {
            var service = second.getBean(ExerciseRecordService.class);
            assertEquals(closed, service.candidate(principal, "closed"));
            assertEquals(closed, service.discard(principal, "closed"));
            assertEquals(recordId, service.candidate(principal, "saved").recordId());
            assertEquals(recordId, service.create(principal, "saved", request).recordId());
            assertEquals(RecordSaveCandidateResponse.Status.SAVED, service.discard(principal, "saved").status());
            var late = assertThrows(ApiException.class, () -> service.create(principal, "closed", request));
            assertEquals("EXERCISE_RECORD_CANDIDATE_CLOSED", late.getCode());
            assertEquals(RecordSaveCandidateResponse.Status.OUTCOME_UNKNOWN, service.candidate(principal, "absent").status());
        }
    }
}
