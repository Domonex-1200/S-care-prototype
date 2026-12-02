package com.scare.app.ui.exercise.live

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.WorkoutSessionProgress
import kotlinx.coroutines.delay

internal data class SetRestOptions(val seconds: Int = 30, val automaticStart: Boolean = false)
internal val LocalSetRestOptions = staticCompositionLocalOf { SetRestOptions() }
internal data class SetRestControls(val seconds: Int, val paused: Boolean, val toggle: () -> Unit,
    val options: SetRestOptions)

/** Rest expiry can start the next set. A fresh eligible frame still gates measurement. */
@Composable
internal fun rememberSetRest(display: LiveDisplay, onEvent: (WorkoutUserEvent) -> Unit): SetRestControls? {
    val resting = display.progress == WorkoutSessionProgress.RESTING
    if (!resting && !display.restExit) return null
    val options = LocalSetRestOptions.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val sendEvent by rememberUpdatedState(onEvent)
    var remaining by rememberSaveable(display.phaseScope, options.seconds) { mutableLongStateOf(options.seconds * 1_000L) }
    var deadline by rememberSaveable(display.phaseScope) { mutableLongStateOf(0L) }
    var paused by rememberSaveable(display.phaseScope) { mutableStateOf(false) }
    var expired by rememberSaveable(display.phaseScope) { mutableStateOf(false) }
    fun pause() {
        if (deadline != 0L) remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
        deadline = 0L
        paused = remaining > 0L
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(resting, paused, lifecycle) {
        if (!resting) {
            if (deadline != 0L) remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
            deadline = 0L
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (paused || expired) return@repeatOnLifecycle
            if (deadline == 0L) deadline = SystemClock.elapsedRealtime() + remaining
            while (!paused) {
                remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
                if (remaining == 0L) {
                    deadline = 0L
                    expired = true
                    if (options.automaticStart) sendEvent(WorkoutUserEvent.START_NEXT_SET_AUTOMATICALLY)
                    break
                }
                delay((remaining - 1L) % 1_000L + 1L)
            }
        }
    }
    if (!resting) return null
    return SetRestControls(((remaining + 999) / 1000).toInt(), paused, {
        if (paused) paused = false else pause()
    }, options)
}
