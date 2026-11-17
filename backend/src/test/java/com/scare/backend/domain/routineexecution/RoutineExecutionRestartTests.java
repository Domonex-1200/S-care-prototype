package com.scare.backend.domain.routineexecution;

import com.scare.backend.BackendApplication;
import com.scare.backend.domain.routine.*;
import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.domain.routineexecution.dto.RoutineExecutionDtos.*;
import com.scare.backend.domain.exerciserecord.*;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.security.JwtPrincipal;
import jakarta.persistence.*;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Local file H2 / application context reopen, not an OS process or production DB restart. */
class RoutineExecutionRestartTests {
    @TempDir Path directory;
    ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(BackendApplication.class).run("--spring.profiles.active=h2", "--server.port=0",
                "--spring.datasource.url=jdbc:h2:file:"+directory.resolve("executions").toAbsolutePath(),
                "--spring.jpa.hibernate.ddl-auto=update", "--spring.jpa.show-sql=false", "--logging.level.root=WARN");
    }
    @Test void suspendedSlotSnapshotAuthorityAndLinkedHistorySurviveReopenAndSourceDeletion() {
        JwtPrincipal principal;
        StartRequest request;
        Response initial;
        long recordId;
        String key=RoutineExecutionIntegrationTests.credential();
        try(var first=start()) {
            var user=first.getBean(UserRepository.class).saveAndFlush(new UserEntity("execution-reopen@example.com","unused"));
            principal=new JwtPrincipal(user.getId(),user.getEmail(),user.getRole());
            var routine=first.getBean(RoutineService.class).create(principal,RoutineExecutionIntegrationTests.routineDraft());
            request=new StartRequest("restart",routine.routineId(),routine.revision(),Scope.ROUTINE,null);
            var service=first.getBean(RoutineExecutionService.class);
            initial=service.start(principal,request,key);
            var record=first.getBean(ExerciseRecordService.class).create(principal,"linked",new ExerciseRecordCreateRequest(
                    ExerciseType.SQUAT,Instant.parse("2026-11-10T00:00:00Z"),Instant.parse("2026-11-10T00:01:00Z"),
                    60000L,10,null,null,List.of()));
            recordId=record.recordId();
            service.linkRecord(principal,initial.executionId(),initial.currentItemId(),recordId,key,1L,initial.revision());
            // Lifecycle preparation only: there is no suspend API in this foundation task.
            new TransactionTemplate(first.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx -> {
                first.getBean(EntityManager.class).createNativeQuery("update routine_executions set status='SUSPENDED',revision=revision+1 where id=:id")
                        .setParameter("id",initial.executionId()).executeUpdate();
            });
        }
        try(var second=start()) {
            var service=second.getBean(RoutineExecutionService.class);
            var current=service.current(principal).execution();
            assertEquals("SUSPENDED",current.status());
            assertEquals(initial.snapshot(),current.snapshot());
            assertEquals(recordId,current.records().getFirst().recordId());
            assertEquals(current,service.start(principal,request,key));
            assertEquals(1,service.checkAuthority(principal,current.executionId(),key,1L).authorityVersion());
            assertThrows(ApiException.class,()->service.start(principal,new StartRequest("blocked",request.routineId(),
                    request.routineRevision(),Scope.ROUTINE,null),key));
            var routines=second.getBean(RoutineService.class);
            assertThrows(ApiException.class,()->routines.delete(principal,request.routineId(),request.routineRevision()));
            // Terminal fixture + slot release simulates a future atomic end command, not a current API.
            new TransactionTemplate(second.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx -> {
                second.getBean(EntityManager.class).createNativeQuery("update routine_executions set status='ABORTED',revision=revision+1 where id=:id")
                        .setParameter("id",initial.executionId()).executeUpdate();
                second.getBean(ExecutionSlotRepository.class).deleteById(principal.userId());
            });
            routines.delete(principal,request.routineId(),request.routineRevision());
        }
        try(var third=start()) {
            var service=third.getBean(RoutineExecutionService.class);
            assertNull(service.current(principal).execution());
            var historical=service.detail(principal,initial.executionId());
            assertEquals("ABORTED",historical.status());
            assertEquals(initial.snapshot(),historical.snapshot());
            assertEquals(recordId,historical.records().getFirst().recordId());
            assertEquals(recordId,third.getBean(ExerciseRecordService.class).detail(principal,recordId).recordId());
            assertThrows(ApiException.class,()->third.getBean(RoutineService.class).detail(principal,request.routineId()));
        }
    }
}
