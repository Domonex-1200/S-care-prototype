package com.scare.backend.domain.exerciserecord;

import java.util.Optional;
import java.time.Instant;
import java.util.stream.Stream;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExerciseRecordRepository extends JpaRepository<ExerciseRecordEntity, Long> {
    Optional<ExerciseRecordEntity> findByOwnerIdAndCandidateId(Long ownerId, String candidateId);
    Optional<ExerciseRecordEntity> findByIdAndOwnerId(Long id, Long ownerId);
    Page<ExerciseRecordEntity> findByOwnerId(Long ownerId, Pageable pageable);
    Page<ExerciseRecordEntity> findByOwnerIdAndStartedAtGreaterThanEqualAndStartedAtLessThan(
            Long ownerId, Instant startInclusive, Instant endExclusive, Pageable pageable);

    @Query("select r.startedAt from ExerciseRecordEntity r where r.owner.id = :ownerId and r.startedAt >= :start and r.startedAt < :end")
    Stream<Instant> streamCalendar(@Param("ownerId") Long ownerId, @Param("start") Instant start, @Param("end") Instant end);

    @Query("select r.startedAt as startedAt, r.payload as payload from ExerciseRecordEntity r where r.owner.id = :ownerId and r.startedAt >= :start and r.startedAt < :end")
    Stream<SummaryRow> streamSummary(@Param("ownerId") Long ownerId, @Param("start") Instant start, @Param("end") Instant end);

    interface SummaryRow {
        Instant getStartedAt();
        String getPayload();
    }
}
