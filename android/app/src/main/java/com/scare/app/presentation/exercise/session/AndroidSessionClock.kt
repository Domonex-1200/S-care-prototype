package com.scare.app.presentation.exercise.session

import android.os.SystemClock
import com.scare.app.session.SessionClock
import java.time.Instant

/** Session elapsed time is independent of UTC and camera frame timestamps. */
class AndroidSessionClock : SessionClock {
    override fun utcNow(): Instant = Instant.now()

    override fun monotonicNowMs(): Long = SystemClock.elapsedRealtime()
}
