package com.scare.backend.domain.routine;

import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoutineRepository extends JpaRepository<RoutineEntity, Long> {
    Optional<RoutineEntity> findByIdAndOwnerIdAndDeletedAtIsNull(Long id, Long ownerId);
    Page<RoutineEntity> findByOwnerIdAndDeletedAtIsNull(Long ownerId, Pageable pageable);
}
