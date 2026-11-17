package com.scare.backend.domain.routineexecution;

import com.scare.backend.BackendApplication;
import com.scare.backend.domain.routine.RoutineService;
import com.scare.backend.domain.routineexecution.dto.RoutineExecutionDtos.*;
import com.scare.backend.domain.exerciserecord.ExerciseRecordService;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.security.JwtPrincipal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import static org.junit.jupiter.api.Assertions.*;

/** Actual production commands across file-H2 context reopen; no lifecycle preparation by native SQL. */
class RoutineProgressRestartTests {
    @TempDir Path directory;
    ConfigurableApplicationContext open() {
        return new SpringApplicationBuilder(BackendApplication.class).run("--spring.profiles.active=h2", "--server.port=0",
                "--spring.datasource.url=jdbc:h2:file:"+directory.resolve("progress").toAbsolutePath(),
                "--spring.jpa.hibernate.ddl-auto=update", "--spring.jpa.show-sql=false", "--logging.level.root=WARN");
    }
    @Test void actualSuspensionReceiptAttemptsAndTerminalHistorySurviveReopen() {
        String key=RoutineExecutionIntegrationTests.credential();
        JwtPrincipal principal;
        Receipt suspended;
        Command suspension;
        Response r;
        long routineId, routineRevision;
        try(var first=open()) {
            var user=first.getBean(UserRepository.class).saveAndFlush(new UserEntity("progress-restart@example.com","unused"));
            principal=new JwtPrincipal(user.getId(),user.getEmail(),user.getRole());
            var routine=first.getBean(RoutineService.class).create(principal,RoutineExecutionIntegrationTests.routineDraft());
            routineId=routine.routineId(); routineRevision=routine.revision();
            var service=first.getBean(RoutineExecutionService.class);
            r=service.start(principal,new StartRequest("reopen",routineId,routineRevision,Scope.ROUTINE,null),key);
            var time=new TimeReport("initial",r.startedAt(),0L);
            String attempt=UUID.randomUUID().toString();
            r=service.command(principal,r.executionId(),new Command("start",r.revision(),CommandType.START_ITEM,r.currentItemId(),attempt,null,null,time),key,1L).execution();
            r=service.command(principal,r.executionId(),new Command("set",r.revision(),CommandType.CHECKPOINT_SET,r.currentItemId(),attempt,new SetResult(1,SetStatus.COMPLETED,10,null),null,time),key,1L).execution();
            suspension=new Command("suspend",r.revision(),CommandType.SUSPEND,null,null,null,null,null);
            suspended=service.command(principal,r.executionId(),suspension,key,1L);
        }
        try(var second=open()) {
            var service=second.getBean(RoutineExecutionService.class);
            assertEquals(suspended,service.command(principal,r.executionId(),suspension,key,1L));
            r=service.current(principal).execution();
            assertEquals("SUSPENDED",r.status()); assertEquals(1,r.records().size());
            var time=new TimeReport("new-process",Instant.now(),0L);
            r=service.command(principal,r.executionId(),new Command("resume",r.revision(),CommandType.RESUME,null,null,null,null,time),key,1L).execution();
            String attempt=UUID.randomUUID().toString();
            r=service.command(principal,r.executionId(),new Command("restart-item",r.revision(),CommandType.START_ITEM,r.currentItemId(),attempt,null,null,time),key,1L).execution();
            r=service.command(principal,r.executionId(),new Command("partial",r.revision(),CommandType.CHECKPOINT_SET,r.currentItemId(),attempt,new SetResult(1,SetStatus.PARTIAL,3,null),null,time),key,1L).execution();
            r=service.command(principal,r.executionId(),new Command("abort",r.revision(),CommandType.ABORT,null,null,null,null,time),key,1L).execution();
            second.getBean(RoutineService.class).delete(principal,routineId,routineRevision);
        }
        try(var third=open()) {
            var service=third.getBean(RoutineExecutionService.class);
            assertNull(service.current(principal).execution());
            assertEquals(r,service.detail(principal,r.executionId()));
            assertEquals("ABORTED",r.status()); assertEquals(new Progress(1,0,3),r.progress());
            assertEquals(2,r.items().getFirst().attempts().size());
            assertEquals(2,r.records().size());
            var records=third.getBean(ExerciseRecordService.class);
            assertEquals(13,r.records().stream().mapToInt(l->records.detail(principal,l.recordId()).repetitionCount()).sum());
        }
    }
}
