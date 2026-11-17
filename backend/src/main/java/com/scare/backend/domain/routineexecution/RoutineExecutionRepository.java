package com.scare.backend.domain.routineexecution;

import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoutineExecutionRepository extends JpaRepository<RoutineExecutionEntity, Long> {
    Optional<RoutineExecutionEntity> findByOwnerIdAndStartKey(Long ownerId, String startKey);
    Optional<RoutineExecutionEntity> findByIdAndOwnerId(Long id, Long ownerId);
    Page<RoutineExecutionEntity> findByOwnerId(Long ownerId, Pageable pageable);
}
