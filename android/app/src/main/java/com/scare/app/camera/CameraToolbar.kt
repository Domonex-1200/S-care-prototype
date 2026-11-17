package com.scare.app.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.ui.theme.*

/** Only UI commands cross this bridge; the camera continues to own its resources. */
internal data class CameraToolbarActions(val front: Boolean, val canAdjust: Boolean,
    val switchCamera: () -> Unit, val adjust: () -> Unit)

internal class CameraToolbarState {
    private var owner: Any? = null
    var actions by mutableStateOf<CameraToolbarActions?>(null)
        private set
    fun publish(owner: Any, actions: CameraToolbarActions) { this.owner = owner; this.actions = actions }
    fun clear(owner: Any) { if (this.owner === owner) { this.owner = null; actions = null } }
}

internal val LocalCameraToolbar = staticCompositionLocalOf<CameraToolbarState?> { null }

@Composable
internal fun CameraToolbar(actions: CameraToolbarActions?, modifier: Modifier = Modifier, stacked: Boolean = false) {
    @Composable fun Control(adjust: Boolean, buttonModifier: Modifier) {
        OutlinedButton(onClick = { if (adjust) actions?.adjust?.invoke() else actions?.switchCamera?.invoke() },
            enabled = actions != null && (!adjust || actions.canAdjust),
            modifier = buttonModifier.heightIn(min = 48.dp).testTag(if (adjust) "camera_adjust" else "camera_switch"),
            shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, ScareDivider),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = ScareSurface,
                contentColor = ScareText, disabledContainerColor = ScareSurface, disabledContentColor = ScareTextMuted)) {
            Text(if (adjust) "카메라 조절" else if (actions?.front == true) "후면으로" else "전면으로",
                style = ScareCaption.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
        }
    }
    if (stacked) Column(modifier.testTag("camera_toolbar"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Control(false, Modifier.fillMaxWidth()); Control(true, Modifier.fillMaxWidth())
    } else Row(modifier.testTag("camera_toolbar"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Control(false, Modifier.weight(1f)); Control(true, Modifier.weight(1f))
    }
}
