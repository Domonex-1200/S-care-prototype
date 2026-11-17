package com.scare.app.pose

/** Immutable provenance captured before bitmap conversion / asynchronous inference. */
data class PoseInputToken(
    val ownerId: String,
    val measurementSegmentId: Long,
    val sequenceNumber: Long,
    val timestampMs: Long
)

data class PoseInputMetadata(val timestampMs: Long, val workoutToken: PoseInputToken?)

/**
 * Bounded because LIVE_STREAM may omit callbacks. Unknown/evicted results may still
 * update the overlay, but must never acquire the currently active workout's identity.
 */
class PoseInputTracker(private val capacity: Int = 64) {
    init {
        require(capacity > 0)
    }

    private val pending = linkedMapOf<Long, PoseInputMetadata>()
    private var lastSubmitted = -1L
    private var isClosed = false

    @Synchronized
    fun register(input: PoseInputMetadata): Boolean {
        if (isClosed || input.timestampMs < 0 || input.timestampMs <= lastSubmitted) return false
        lastSubmitted = input.timestampMs
        pending[input.timestampMs] = input
        while (pending.size > capacity) pending.remove(pending.keys.first())
        return true
    }

    @Synchronized
    fun take(timestampMs: Long): PoseInputMetadata? = pending.remove(timestampMs)

    @Synchronized
    fun forget(timestampMs: Long) {
        pending.remove(timestampMs)
    }

    @Synchronized
    fun close() {
        isClosed = true
        pending.clear()
    }
}
