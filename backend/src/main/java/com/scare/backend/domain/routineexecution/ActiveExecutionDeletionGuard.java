package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.routine.RoutineDeletionGuard;
import com.scare.backend.global.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ActiveExecutionDeletionGuard implements RoutineDeletionGuard {
    private final ExecutionSlotRepository slots;
    public ActiveExecutionDeletionGuard(ExecutionSlotRepository slots) { this.slots = slots; }
    @Override public void checkDeletable(Long ownerId, Long routineId) {
        slots.findById(ownerId).ifPresent(slot -> {
            if (slot.getExecution().getSourceRoutineId().equals(routineId))
                throw new ApiException(HttpStatus.CONFLICT, "ROUTINE_HAS_ACTIVE_EXECUTION", "Active/resumable execution prevents deletion.");
        });
    }
}
