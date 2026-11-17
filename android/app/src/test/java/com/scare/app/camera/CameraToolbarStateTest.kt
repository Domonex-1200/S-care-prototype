package com.scare.app.camera

import org.junit.Assert.*
import org.junit.Test

class CameraToolbarStateTest {
    @Test fun `disposing old lens cannot clear new lens toolbar`() {
        val state = CameraToolbarState()
        val old = Any(); val current = Any()
        state.publish(old, CameraToolbarActions(false, true, {}, {}))
        val newActions = CameraToolbarActions(true, false, {}, {})
        state.publish(current, newActions)
        state.clear(old)
        assertSame(newActions, state.actions)
        state.clear(current)
        assertNull(state.actions)
    }
    @Test fun `external toolbar forwards commands to current camera only`() {
        val state = CameraToolbarState(); val owner = Any()
        var oldCalls = 0; var switchCalls = 0; var adjustCalls = 0
        state.publish(Any(), CameraToolbarActions(false, true, { oldCalls++ }, { oldCalls++ }))
        state.publish(owner, CameraToolbarActions(true, true, { switchCalls++ }, { adjustCalls++ }))
        state.actions!!.switchCamera(); state.actions!!.adjust()
        assertEquals(0, oldCalls); assertEquals(1, switchCalls); assertEquals(1, adjustCalls)
        state.clear(owner); assertNull(state.actions)
    }
}
