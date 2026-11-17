package com.scare.backend.domain.routineexecution;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExecutionRecordLinkRepository extends JpaRepository<ExecutionRecordLinkEntity, Long> {
    List<ExecutionRecordLinkEntity> findByExecution_IdOrderByRecordIdAsc(Long executionId);
}
