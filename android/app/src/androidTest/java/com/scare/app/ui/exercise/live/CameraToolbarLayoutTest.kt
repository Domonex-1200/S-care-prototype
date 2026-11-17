package com.scare.app.ui.exercise.live

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.camera.*
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.ui.components.ScareVisualTone
import com.scare.app.ui.theme.ScareTheme
import org.junit.*
import org.junit.Assert.*

class CameraToolbarLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val settings = testVoiceSettings(false)
    private var switched = 0; private var adjusted = 0
    @After fun close() { settings.close() }
    private fun show(small: Boolean = false) {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalVoiceCoachingSettings provides settings,
                LocalCoachingSpeechEngineFactory provides { RecordingSpeechEngine() },
                LocalDensity provides Density(density.density, if (small) 2f else 1f)) {
                val display = LiveDisplay(R.string.live_measuring, R.string.live_measuring, R.string.live_measuring_body,
                    ScareVisualTone.Measuring, listOf(LiveControl(WorkoutUserEvent.PAUSE, R.string.live_pause),
                        LiveControl(WorkoutUserEvent.REQUEST_EXIT, R.string.live_finished)),
                    metrics = listOf(LiveMetric("0", R.string.live_total_repetitions), LiveMetric("10", R.string.live_goal_repetitions)),
                    mode = LiveScreenMode.CAMERA, progress = WorkoutSessionProgress.MEASURING)
                ExerciseLiveContent("스쿼트", display, {},
                    Modifier.width(if (small) 320.dp else 390.dp).height(if (small) 500.dp else 844.dp)) { modifier ->
                    val toolbar = LocalCameraToolbar.current!!
                    val owner = remember { Any() }
                    val actions = remember { CameraToolbarActions(false, true, { switched++ }, { adjusted++ }) }
                    SideEffect { toolbar.publish(owner, actions) }
                    DisposableEffect(toolbar, owner) { onDispose { toolbar.clear(owner) } }
                    Box(modifier)
                }
            }
        } }
    }
    @Test fun controlsStayAboveVideoAndFooterFitsNormalViewport() {
        show()
        val toolbar = compose.onNodeWithTag("camera_toolbar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val video = compose.onNodeWithTag("live_camera").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(toolbar.bottom <= video.top)
        compose.onNodeWithTag("camera_switch").performClick()
        compose.onNodeWithTag("camera_adjust").performClick()
        compose.onNodeWithTag("live_action_PAUSE").assertIsDisplayed()
        compose.onNodeWithTag("live_action_REQUEST_EXIT").assertIsDisplayed()
        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
        compose.runOnIdle { assertEquals(1, switched); assertEquals(1, adjusted) }
    }
    @Test fun largeTextKeepsTopCameraControlsAndBottomActionsReachable() {
        show(small = true)
        compose.onNodeWithTag("camera_switch").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("camera_adjust").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("live_action_PAUSE").performScrollTo().assertIsDisplayed()
        compose.onAllNodes(hasScrollAction()).assertCountEquals(1)
    }
}
