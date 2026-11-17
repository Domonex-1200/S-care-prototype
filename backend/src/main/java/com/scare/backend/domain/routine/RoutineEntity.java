package com.scare.backend.domain.routine;

import com.scare.backend.domain.user.UserEntity;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Entity
@Table(name = "routines", indexes = @Index(name = "ix_routine_owner_deleted_id", columnList = "owner_id,deleted_at,id"))
public class RoutineEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Version private Long revision;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false) private UserEntity owner;
    @Column(nullable = false, length = 100) private String name;
    private Long sourceTemplateId;
    private Long sourceTemplateRevision;
    @ElementCollection
    @CollectionTable(name = "routine_items", joinColumns = @JoinColumn(name = "routine_id"),
            uniqueConstraints = @UniqueConstraint(name = "uk_routine_item", columnNames = {"routine_id", "item_id"}))
    @OrderBy("position ASC")
    private List<RoutineItem> items = new ArrayList<>();
    @Column(nullable = false) private Instant createdAt;
    @Column(nullable = false) private Instant updatedAt;
    @Column(name = "deleted_at") private Instant deletedAt;

    protected RoutineEntity() {}
    RoutineEntity(UserEntity owner, String name, List<RoutineItem> items, Long sourceTemplateId, Long sourceTemplateRevision) {
        this.owner = owner;
        this.name = name;
        this.items.addAll(items);
        this.sourceTemplateId = sourceTemplateId;
        this.sourceTemplateRevision = sourceTemplateRevision;
        this.createdAt = now();
        this.updatedAt = createdAt;
    }
    void replace(String name, List<RoutineItem> items) {
        this.name = name;
        this.items.clear();
        this.items.addAll(items);
        this.updatedAt = now();
    }
    void delete() { this.deletedAt = now(); this.updatedAt = deletedAt; }
    private static Instant now() { return Instant.now().truncatedTo(ChronoUnit.MICROS); }
    public Long getId() { return id; }
    public Long getRevision() { return revision; }
    public String getName() { return name; }
    public Long getSourceTemplateId() { return sourceTemplateId; }
    public Long getSourceTemplateRevision() { return sourceTemplateRevision; }
    public List<RoutineItem> getItems() { return Collections.unmodifiableList(items); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
