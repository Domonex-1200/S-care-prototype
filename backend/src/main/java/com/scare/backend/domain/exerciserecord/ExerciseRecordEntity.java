package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.user.UserEntity;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "exercise_records", uniqueConstraints = @UniqueConstraint(name = "uk_record_owner_candidate", columnNames = {"owner_id", "candidate_id"}))
public class ExerciseRecordEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private UserEntity owner;
    @Column(name = "candidate_id", nullable = false, length = 128)
    private String candidateId;
    @Column(nullable = false) private Instant startedAt;
    @Column(nullable = false) private Instant createdAt;
    @Lob @Column(nullable = false) private String payload;
    protected ExerciseRecordEntity() {}
    public ExerciseRecordEntity(UserEntity owner, String candidateId, Instant startedAt, String payload) {
        this.owner = owner; this.candidateId = candidateId; this.startedAt = startedAt;
        this.payload = payload; this.createdAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
    public Long getId() { return id; }
    public String getPayload() { return payload; }
    public Instant getCreatedAt() { return createdAt; }
}
