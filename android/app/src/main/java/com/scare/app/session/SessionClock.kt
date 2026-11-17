package com.scare.app.session

import java.time.Instant

/** UTC is observational; elapsed time uses a nonnegative, nondecreasing monotonic source. */
interface SessionClock {
    fun utcNow(): Instant

    fun monotonicNowMs(): Long
}
