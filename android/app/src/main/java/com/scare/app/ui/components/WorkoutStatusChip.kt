package com.scare.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareError
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSpacing
import com.scare.app.ui.theme.ScareSuccess
import com.scare.app.ui.theme.ScareSurfaceRaised
import com.scare.app.ui.theme.ScareTextMuted
import com.scare.app.ui.theme.ScareWarning

/** UI appearance only, never an exercise/domain state or posture verdict. */
enum class ScareVisualTone { Neutral, Preparing, Measuring, Warning, Error }

internal fun ScareVisualTone.contentColor(): Color = when (this) {
    ScareVisualTone.Neutral -> ScareTextMuted
    ScareVisualTone.Preparing -> ScarePrimary
    ScareVisualTone.Measuring -> ScareSuccess
    ScareVisualTone.Warning -> ScareWarning
    ScareVisualTone.Error -> ScareError
}

@Composable
fun WorkoutStatusChip(text: String, modifier: Modifier = Modifier, tone: ScareVisualTone = ScareVisualTone.Neutral) {
    Surface(modifier, color = ScareSurfaceRaised, shape = RoundedCornerShape(ScareRadius.Control)) {
        Text(text, color = tone.contentColor(), style = ScareCaption,
            modifier = Modifier.padding(horizontal = ScareSpacing.Medium, vertical = ScareSpacing.Small))
    }
}
