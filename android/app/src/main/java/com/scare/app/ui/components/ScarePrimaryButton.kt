package com.scare.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.ui.theme.ScareBackground
import com.scare.app.ui.theme.ScareDimensions
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSpacing
import com.scare.app.ui.theme.ScareSurfaceRaised
import com.scare.app.ui.theme.ScareTextMuted

@Composable
fun ScarePrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, loading: Boolean = false) {
    val loadingLabel = stringResource(R.string.scare_processing)
    val loadingAppearance = enabled && loading
    Button(onClick = onClick, enabled = enabled && !loading,
        modifier = modifier.heightIn(min = ScareDimensions.ButtonMinHeight).semantics {
            if (loading) { stateDescription = loadingLabel; liveRegion = LiveRegionMode.Polite }
        },
        shape = RoundedCornerShape(ScareRadius.Control),
        colors = ButtonDefaults.buttonColors(containerColor = ScarePrimary, contentColor = ScareBackground,
            disabledContainerColor = if (loadingAppearance) ScarePrimary else ScareSurfaceRaised,
            disabledContentColor = if (loadingAppearance) ScareBackground else ScareTextMuted)) {
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ScareSpacing.Small)) {
            if (loading) CircularProgressIndicator(Modifier.size(18.dp),
                color = if (loadingAppearance) ScareBackground else ScareTextMuted, strokeWidth = 2.dp)
            Text(if (loading) loadingLabel else text)
        }
    }
}
