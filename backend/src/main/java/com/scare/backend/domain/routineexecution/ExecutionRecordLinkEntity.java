package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.exerciserecord.ExerciseRecordEntity;
import jakarta.persistence.*;

/** References records without cascade delete, never references the live routine or live item row. */
@Entity
@Table(name = "routine_execution_records")
public class ExecutionRecordLinkEntity {
    @Id private Long recordId;
    @MapsId @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "record_id", nullable = false) private ExerciseRecordEntity record;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "execution_id", nullable = false) private RoutineExecutionEntity execution;
    @Column(nullable = false, length = 36) private String executionItemId;
    protected ExecutionRecordLinkEntity() {}
    ExecutionRecordLinkEntity(ExerciseRecordEntity record, RoutineExecutionEntity execution, String itemId) {
        this.record = record; this.execution = execution; this.executionItemId = itemId;
    }
    public Long getRecordId() { return recordId; }
    public Long getExecutionId() { return execution.getId(); }
    public String getExecutionItemId() { return executionItemId; }
}
