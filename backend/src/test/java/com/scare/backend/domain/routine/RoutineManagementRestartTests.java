package com.scare.backend.domain.routine;

import com.scare.backend.BackendApplication;
import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.security.JwtPrincipal;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import static org.junit.jupiter.api.Assertions.*;

/** File H2/local application reopen only, not an external DB or process restart claim. */
class RoutineManagementRestartTests {
    @TempDir Path directory;
    ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(BackendApplication.class).run("--spring.profiles.active=h2", "--server.port=0",
                "--spring.datasource.url=jdbc:h2:file:"+directory.resolve("routines").toAbsolutePath(),
                "--spring.jpa.hibernate.ddl-auto=update", "--spring.jpa.show-sql=false", "--logging.level.root=WARN");
    }
    @Test void definitionsCopiesAndSoftDeletionSurviveReopenWithoutDemoSeeding() {
        RoutineResponse kept;
        Long deletedId;
        JwtPrincipal principal;
        RoutineTemplateResponse template;
        try (var first = start()) {
            var user = first.getBean(UserRepository.class).saveAndFlush(new UserEntity("routine-restart@example.com", "unused"));
            principal = new JwtPrincipal(user.getId(), user.getEmail(), user.getRole());
            var service = first.getBean(RoutineService.class);
            assertEquals(1, first.getBeansOfType(RoutineDeletionGuard.class).size());
            assertEquals(0, service.templates(principal,0,20).totalElements());
            var fixture = first.getBean(RoutineTemplateRepository.class).saveAndFlush(new RoutineTemplateEntity(
                    "테스트 fixture", true, RoutineManagementIntegrationTests.draft().items()));
            template = service.template(principal, fixture.getId());
            kept = service.copy(principal, fixture.getId(), new RoutineCopyRequest("보존 복사본", fixture.getRevision()));
            var deleted = service.create(principal, RoutineManagementIntegrationTests.draft());
            deletedId = deleted.routineId();
            service.delete(principal, deletedId, deleted.revision());
        }
        try (var second = start()) {
            var service = second.getBean(RoutineService.class);
            assertEquals(kept, service.detail(principal, kept.routineId()));
            assertEquals(template, service.template(principal, template.templateId()));
            assertEquals(1, service.list(principal,0,20).totalElements());
            assertTrue(second.getBean(RoutineRepository.class).findByIdAndOwnerIdAndDeletedAtIsNull(deletedId, principal.userId()).isEmpty());
            assertTrue(second.getBean(RoutineRepository.class).findById(deletedId).isPresent());
        }
    }
}
