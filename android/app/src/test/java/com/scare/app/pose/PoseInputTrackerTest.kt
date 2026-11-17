package com.scare.app.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseInputTrackerTest {
    @Test
    fun `callback receives original token despite current session changes`() {
        val tracker = PoseInputTracker()
        val old = PoseInputMetadata(10, PoseInputToken("old", 1, 1, 10))
        val new = PoseInputMetadata(20, PoseInputToken("new", 1, 1, 20))
        tracker.register(old)
        tracker.register(new)
        assertEquals(old, tracker.take(10))
        assertEquals(new, tracker.take(20))
    }

    @Test
    fun `duplicate reverse and negative input timestamps are rejected`() {
        val tracker = PoseInputTracker()
        assertTrue(tracker.register(PoseInputMetadata(10, null)))
        assertFalse(tracker.register(PoseInputMetadata(10, null)))
        assertFalse(tracker.register(PoseInputMetadata(9, null)))
        assertFalse(tracker.register(PoseInputMetadata(-1, null)))
        tracker.take(10)
        assertFalse(tracker.register(PoseInputMetadata(10, null)))
    }

    @Test
    fun `missing callbacks have bounded metadata and cannot be reattributed`() {
        val tracker = PoseInputTracker(2)
        (1L..3L).forEach { tracker.register(PoseInputMetadata(it, PoseInputToken("owner", 1, it, it))) }
        assertNull(tracker.take(1))
        assertEquals(2L, tracker.take(2)?.workoutToken?.sequenceNumber)
        assertNull(tracker.take(2))
        assertNull(tracker.take(99))
    }

    @Test
    fun `out of order callbacks retain their own provenance and duplicate consumes nothing`() {
        val tracker = PoseInputTracker()
        tracker.register(PoseInputMetadata(10, PoseInputToken("owner", 1, 1, 10)))
        tracker.register(PoseInputMetadata(20, PoseInputToken("owner", 1, 2, 20)))
        assertEquals(2L, tracker.take(20)?.workoutToken?.sequenceNumber)
        assertEquals(1L, tracker.take(10)?.workoutToken?.sequenceNumber)
        assertNull(tracker.take(20))
    }

    @Test
    fun `overlay only inputs and failed submissions never create workout provenance`() {
        val tracker = PoseInputTracker()
        tracker.register(PoseInputMetadata(10, null))
        assertNull(tracker.take(10)?.workoutToken)
        tracker.register(PoseInputMetadata(20, PoseInputToken("owner", 1, 1, 20)))
        tracker.forget(20)
        assertNull(tracker.take(20))
    }

    @Test
    fun `closed tracker cannot retain or accept callbacks`() {
        val tracker = PoseInputTracker()
        tracker.register(PoseInputMetadata(10, null))
        tracker.close()
        assertNull(tracker.take(10))
        assertFalse(tracker.register(PoseInputMetadata(20, null)))
    }
}
