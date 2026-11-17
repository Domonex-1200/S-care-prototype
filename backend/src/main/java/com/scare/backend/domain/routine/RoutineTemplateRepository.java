package com.scare.backend.domain.routine;

import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoutineTemplateRepository extends JpaRepository<RoutineTemplateEntity, Long> {
    Optional<RoutineTemplateEntity> findByIdAndPublishedTrue(Long id);
    Page<RoutineTemplateEntity> findByPublishedTrue(Pageable pageable);
}
