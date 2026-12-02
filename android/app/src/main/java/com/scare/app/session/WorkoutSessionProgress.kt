package com.scare.app.session

enum class WorkoutSessionProgress {
    READY,
    PREPARING,
    MEASURING,
    PAUSED,
    RESTING,
    EXIT_CONFIRMING,
    DISCARD_CONFIRMING,
    SAVE_PENDING,
    SAVE_FAILED_AWAITING_CHOICE,
    CONTRACT_VIOLATION,
    FINISHED
}

enum class WorkoutPreparationReason {
    INITIAL,
    RESUME,
    NEXT_SET,
    AUTOMATIC_NEXT_SET,
    SAVE_RETURN,
    ANALYSIS_RECOVERY
}

internal fun WorkoutPreparationReason?.usesRecoveryCountdown(): Boolean =
    this == WorkoutPreparationReason.ANALYSIS_RECOVERY || this == WorkoutPreparationReason.RESUME ||
        this == WorkoutPreparationReason.SAVE_RETURN
