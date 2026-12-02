package com.scare.app.session

import com.scare.app.analysis.common.PoseTrackingStatus.*
import org.junit.Assert.*
import org.junit.Test

class PreparationWindowTest {
    @Test fun `recovery uses its own duration and counted rest still requires a valid pose`() {
        val window = PreparationWindow(5000, 3000)
        assertFalse(window.observe(TRACKING, true, true, 0))
        assertEquals(5, window.view.remainingSeconds)
        window.reset()
        for (second in 0..2) {
            assertFalse(window.observe(TRACKING, true, true, second * 1000L, recovering = true))
            assertEquals(3 - second, window.view.remainingSeconds)
        }
        assertTrue(window.observe(TRACKING, true, true, 3000, recovering = true))
        window.reset()
        assertFalse(window.observe(NO_POSE, false, true, 4000, restAlreadyCounted = true))
        assertTrue(window.observe(TRACKING, true, true, 4100, restAlreadyCounted = true))
    }
    @Test fun `five seconds require continuously eligible observations`() {
        val window = PreparationWindow(5000)
        for (second in 0..4) {
            assertFalse(window.observe(TRACKING, true, true, second * 1000L))
            assertEquals(5 - second, window.view.remainingSeconds)
        }
        assertTrue(window.observe(TRACKING, true, true, 5000))
    }
    @Test fun `tracking loss and unsuitable starting position restart the full countdown`() {
        for (tracking in com.scare.app.analysis.common.PoseTrackingStatus.entries) {
            val window = PreparationWindow(5000)
            window.observe(TRACKING, true, true, 0)
            window.observe(TRACKING, true, true, 1000)
            window.observe(tracking, false, true, 1500)
            assertFalse(window.observe(TRACKING, true, true, 2000))
            assertEquals(5, window.view.remainingSeconds)
        }
    }
    @Test fun `missing pose is red and low confidence or wrong position is yellow`() {
        val window = PreparationWindow(5000)
        window.observe(NO_POSE, false, true, 0)
        assertEquals(CameraReadiness.MISSING, window.view.level)
        window.observe(LOW_CONFIDENCE, false, true, 1)
        assertEquals(CameraReadiness.ADJUST, window.view.level)
        window.observe(TRACKING, false, true, 2)
        assertEquals(CameraReadiness.ADJUST, window.view.level)
    }

    @Test fun `a brief geometry or tracking miss does not restart an active countdown`() {
        for (tracking in listOf(TRACKING, LOW_CONFIDENCE, NO_POSE)) {
            val window = PreparationWindow(5_000)
            for (ms in 0L..4_800L step 200L) window.observe(TRACKING, true, true, ms)
            assertFalse(window.observe(tracking, false, true, 4_900))
            assertTrue(window.observe(TRACKING, true, true, 5_000))
        }
    }
    @Test fun `silent camera gap cannot complete preparation`() {
        val window = PreparationWindow(5000)
        window.observe(TRACKING, true, true, 0)
        assertTrue(window.isStale(5000))
        assertFalse(window.observe(TRACKING, true, true, 5000))
        assertEquals(5, window.view.remainingSeconds)
    }
    @Test fun `movement after preparation does not require standing still`() {
        val window = PreparationWindow(5000)
        assertTrue(window.observe(TRACKING, true, false, 0))
        assertNull(window.view.remainingSeconds)
    }
    @Test fun `reset requires a new complete observation window`() {
        val window = PreparationWindow(3000)
        window.observe(TRACKING, true, true, 0)
        window.reset()
        assertFalse(window.isStale(10000))
        assertFalse(window.observe(TRACKING, true, true, 10000))
        assertEquals(3, window.view.remainingSeconds)
    }
}
