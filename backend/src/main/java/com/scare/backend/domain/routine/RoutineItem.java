package com.scare.backend.domain.routine;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.routine.dto.*;
import jakarta.persistence.*;
import java.util.UUID;

/** Live definition value. Future execution items must copy values, not reference these rows. */
@Embeddable
public class RoutineItem {
    @Column(name = "item_id", nullable = false, length = 36)
    private String itemId;
    @Column(name = "item_position", nullable = false)
    private int position;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16)
    private ExerciseType exerciseType;
    @Column(nullable = false) private int setCount;
    private Integer repetitionsPerSet;
    private Long holdDurationMsPerSet;
    @Column(nullable = false) private long restAfterMs;

    protected RoutineItem() {}
    RoutineItem(String itemId, int position, RoutineWriteRequest.Item item) {
        this.itemId = itemId;
        this.position = position;
        this.exerciseType = item.exerciseType();
        this.setCount = item.goal().setCount();
        this.repetitionsPerSet = item.goal().repetitionsPerSet();
        this.holdDurationMsPerSet = item.goal().holdDurationMsPerSet();
        this.restAfterMs = item.restAfterMs();
    }
    RoutineItem copyFor(int newPosition) {
        var r = response();
        return new RoutineItem(UUID.randomUUID().toString(), newPosition,
                new RoutineWriteRequest.Item(null, r.exerciseType(), r.goal(), r.restAfterMs()));
    }
    public String getItemId() { return itemId; }
    public RoutineResponse.Item response() {
        return new RoutineResponse.Item(itemId, position, exerciseType,
                new RoutineWriteRequest.Goal(setCount, repetitionsPerSet, holdDurationMsPerSet), restAfterMs);
    }
}
