package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.user.UserEntity;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "routine_executions", uniqueConstraints = @UniqueConstraint(name = "uk_execution_owner_start",
        columnNames = {"owner_id", "start_key"}), indexes = @Index(name = "ix_execution_owner_id", columnList = "owner_id,id"))
public class RoutineExecutionEntity {
    public enum Status { RUNNING, SUSPENDED, COMPLETED, PARTIALLY_COMPLETED, ABORTED }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Version @Column(nullable = false) private Long revision;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false) private UserEntity owner;
    @Column(name = "start_key", nullable = false, length = 128) private String startKey;
    @Lob @Column(nullable = false) private String startPayload;
    @Lob @Column(nullable = false) private String snapshotPayload;
    @Column(nullable = false) private Long sourceRoutineId;
    @Column(nullable = false) private long sourceRoutineRevision;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 32) private Status status = Status.RUNNING;
    @Column(nullable = false, length = 64) private String authorityKeyHash;
    @Column(nullable = false) private long authorityVersion = 1;
    @Column(nullable = false, length = 36) private String currentItemId;
    @Column(nullable = false) private Instant startedAt;

    protected RoutineExecutionEntity() {}
    RoutineExecutionEntity(UserEntity owner, String startKey, String startPayload, String snapshotPayload,
                           Long routineId, long routineRevision, String keyHash, String firstItemId) {
        this.owner = owner; this.startKey = startKey; this.startPayload = startPayload;
        this.snapshotPayload = snapshotPayload; this.sourceRoutineId = routineId;
        this.sourceRoutineRevision = routineRevision; this.authorityKeyHash = keyHash;
        this.currentItemId = firstItemId;
        this.startedAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
    // Nullable for pre-progress executions; decoded lazily from their immutable snapshot.
    @Lob private String progressPayload;
    private Instant endedAt;
    void progress(String payload, String currentItemId, Status status, Instant endedAt) {
        this.progressPayload = payload; this.currentItemId = currentItemId;
        this.status = status; this.endedAt = endedAt == null ? null : endedAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
    public String getProgressPayload() { return progressPayload; }
    public Instant getEndedAt() { return endedAt; }
    @Column(nullable = false) private long recordLinkCount;
    void recordLinked() { recordLinkCount = Math.addExact(recordLinkCount, 1); }
    public Long getId() { return id; }
    public Long getRevision() { return revision; }
    public String getStartPayload() { return startPayload; }
    public String getSnapshotPayload() { return snapshotPayload; }
    public Long getSourceRoutineId() { return sourceRoutineId; }
    public long getSourceRoutineRevision() { return sourceRoutineRevision; }
    public Status getStatus() { return status; }
    public String getAuthorityKeyHash() { return authorityKeyHash; }
    public long getAuthorityVersion() { return authorityVersion; }
    public String getCurrentItemId() { return currentItemId; }
    public Instant getStartedAt() { return startedAt; }
}
