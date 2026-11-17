package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.user.UserEntity;
import jakarta.persistence.*;

/** Durable account-wide slot, retained through SUSPENDED; future terminal commands release it atomically. */
@Entity
@Table(name = "routine_execution_slots")
public class ExecutionSlotEntity {
    @Id private Long ownerId;
    @MapsId @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false) private UserEntity owner;
    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "execution_id", nullable = false, unique = true) private RoutineExecutionEntity execution;
    protected ExecutionSlotEntity() {}
    ExecutionSlotEntity(UserEntity owner, RoutineExecutionEntity execution) { this.owner = owner; this.execution = execution; }
    public RoutineExecutionEntity getExecution() { return execution; }
}
