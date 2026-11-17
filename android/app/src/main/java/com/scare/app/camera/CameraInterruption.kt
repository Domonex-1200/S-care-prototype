package com.scare.app.camera

import androidx.compose.runtime.staticCompositionLocalOf

/** The session owner invalidates in-flight frames before lens/zoom changes. */
val LocalCameraInterruption = staticCompositionLocalOf<() -> Unit> { {} }
