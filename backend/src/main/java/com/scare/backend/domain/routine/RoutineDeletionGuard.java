package com.scare.backend.domain.routine;

/**
 * Execution integration seam, called inside the transaction holding the owner row write lock.
 * Future execution start/resume/finish must share this lock before reading the live routine.
 * Implementations must reject active/resumable executions with a conflict ApiException.
 * ActiveExecutionDeletionGuard now checks the persisted account slot for running/suspended executions.
 * Full item-finalization and execution lifecycle transitions remain follow-up work.
 */
public interface RoutineDeletionGuard {
    void checkDeletable(Long ownerId, Long routineId);
}
