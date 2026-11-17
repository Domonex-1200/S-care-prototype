package com.scare.backend.domain.exerciserecord;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecordSaveClosureRepository extends JpaRepository<RecordSaveClosureEntity, Long> {
    Optional<RecordSaveClosureEntity> findByOwnerIdAndCandidateId(Long ownerId, String candidateId);
}
