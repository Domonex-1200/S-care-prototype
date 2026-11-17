package com.scare.app.camera

/** Serializes provider readiness with disposal; each Camera effect owns its own guard. */
internal class CameraEffectLifecycle {
    private var disposed = false

    @Synchronized
    fun runIfActive(action: () -> Unit) {
        if (!disposed) action()
    }

    @Synchronized
    fun dispose(cleanup: () -> Unit) {
        if (disposed) return
        disposed = true
        cleanup()
    }
}
