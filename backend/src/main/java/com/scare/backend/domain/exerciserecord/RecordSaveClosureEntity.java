package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.user.UserEntity;
import jakarta.persistence.*;
import java.time.Instant;

/** Durable negative result. Never expire while requests using this identity can arrive. */
@Entity
@Table(name = "record_save_closures", uniqueConstraints = @UniqueConstraint(
        name = "uk_closure_owner_candidate", columnNames = {"owner_id", "candidate_id"}))
public class RecordSaveClosureEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private UserEntity owner;
    @Column(name = "candidate_id", nullable = false, length = 128)
    private String candidateId;
    @Column(nullable = false)
    private Instant closedAt;

    protected RecordSaveClosureEntity() {}
    public RecordSaveClosureEntity(UserEntity owner, String candidateId) {
        this.owner = owner;
        this.candidateId = candidateId;
        this.closedAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
    public Instant getClosedAt() { return closedAt; }
}
