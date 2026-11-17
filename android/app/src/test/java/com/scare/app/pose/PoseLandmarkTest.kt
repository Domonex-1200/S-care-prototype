package com.scare.app.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PoseLandmarkTest {

    @Test
    fun `MediaPipe index maps to correct pose landmark`() {
        assertEquals(
            PoseLandmark.NOSE,
            PoseLandmark.fromMediaPipeIndex(0)
        )

        assertEquals(
            PoseLandmark.LEFT_SHOULDER,
            PoseLandmark.fromMediaPipeIndex(11)
        )

        assertEquals(
            PoseLandmark.RIGHT_HIP,
            PoseLandmark.fromMediaPipeIndex(24)
        )

        assertEquals(
            PoseLandmark.RIGHT_FOOT_INDEX,
            PoseLandmark.fromMediaPipeIndex(32)
        )
    }

    @Test
    fun `all MediaPipe pose landmark indices are mapped`() {
        val mapped = (0..32)
            .mapNotNull(PoseLandmark::fromMediaPipeIndex)

        assertEquals(33, mapped.size)
        assertEquals(33, mapped.toSet().size)
    }

    @Test
    fun `invalid MediaPipe index returns null`() {
        assertNull(PoseLandmark.fromMediaPipeIndex(-1))
        assertNull(PoseLandmark.fromMediaPipeIndex(33))
    }
}