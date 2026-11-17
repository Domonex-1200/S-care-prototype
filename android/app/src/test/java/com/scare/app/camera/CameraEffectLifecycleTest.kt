package com.scare.app.camera

import org.junit.Assert.*
import org.junit.Test

class CameraEffectLifecycleTest {
    @Test fun `provider pending then dispose then ready never accesses closed resources or binds`() {
        val lifetime = CameraEffectLifecycle()
        var providerReads = 0
        var resourceUses = 0
        var binds = 0
        var closed = false
        var cleanups = 0
        val providerReady = {
            lifetime.runIfActive {
                providerReads++
                check(!closed)
                resourceUses++
                binds++
            }
        }
        lifetime.dispose { closed = true; cleanups++ }
        providerReady()
        assertEquals(0, providerReads)
        assertEquals(0, resourceUses)
        assertEquals(0, binds)
        assertEquals(1, cleanups)
    }

    @Test fun `active provider binds once and dispose unbinds and cleans once`() {
        val lifetime = CameraEffectLifecycle()
        var binds = 0
        var unbinds = 0
        var cleanups = 0
        var bound = false
        val ready = { lifetime.runIfActive { binds++; bound = true } }
        ready()
        assertEquals(1, binds)
        lifetime.dispose { if (bound) { unbinds++; bound = false }; cleanups++ }
        lifetime.dispose { fail("duplicate cleanup") }
        ready()
        assertFalse(bound)
        assertEquals(1, binds)
        assertEquals(1, unbinds)
        assertEquals(1, cleanups)
    }

    @Test fun `old disposed callback cannot use or unbind the next camera effect`() {
        val old = CameraEffectLifecycle()
        val next = CameraEffectLifecycle()
        var oldBinds = 0
        var nextBinds = 0
        var nextUnbinds = 0
        val oldReady = { old.runIfActive { oldBinds++ } }
        old.dispose {}
        next.runIfActive { nextBinds++ }
        oldReady()
        assertEquals(0, oldBinds)
        assertEquals(1, nextBinds)
        assertEquals(0, nextUnbinds)
        next.dispose { nextUnbinds++ }
        assertEquals(1, nextUnbinds)
    }
}
