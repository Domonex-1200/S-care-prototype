package com.scare.backend.domain.posefeedback;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.Pageable;
import java.time.Instant;
import java.util.*;

public interface PoseEvaluationRepository extends JpaRepository<PoseEvaluationEntity, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PoseEvaluationEntity e where e.recordId = :id")
    Optional<PoseEvaluationEntity> lockById(Long id);
    @Query("select e.recordId from PoseEvaluationEntity e where e.status = 'QUEUED' or (e.status = 'RUNNING' and e.leaseUntil < :now) order by e.recordId")
    List<Long> pending(Instant now, Pageable page);
}
