package com.scare.backend.domain.routineexecution;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ExecutionCommandRepository extends JpaRepository<ExecutionCommandEntity, Long> {
    Optional<ExecutionCommandEntity> findByExecution_IdAndCommandId(long executionId, String commandId);
}
