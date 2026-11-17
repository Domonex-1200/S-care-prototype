package com.scare.app.session

/** Per-set accepted hold target. Wall-clock session time is a separate quantity. */
data class PlankWorkoutGoal(val holdDurationMsPerSet: Long, val setCount: Int) {
    init {
        require(holdDurationMsPerSet > 0 && setCount > 0)
        require(holdDurationMsPerSet <= Long.MAX_VALUE / setCount)
    }
}