package com.scare.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareHeadingMedium
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSpacing
import com.scare.app.ui.theme.ScareSurface
import com.scare.app.ui.theme.ScareSurfaceRaised
import com.scare.app.ui.theme.ScareText
import com.scare.app.ui.theme.ScareTextMuted

@Composable
fun ExerciseListCard(title: String, description: String, abbreviation: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true) {
    Surface(onClick = onClick, enabled = enabled, color = ScareSurface,
        shape = RoundedCornerShape(ScareRadius.Card), modifier = modifier.heightIn(min = 118.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ScareSpacing.Small)) {
                Text(title, color = if (enabled) ScareText else ScareTextMuted,
                    style = ScareHeadingMedium.copy(fontSize = 20.sp, lineHeight = 28.sp))
                Text(description, color = ScareTextMuted, style = ScareCaption)
            }
            Surface(color = ScareSurfaceRaised, shape = RoundedCornerShape(ScareRadius.Card)) {
                Box(Modifier.sizeIn(minWidth = 72.dp, minHeight = 72.dp).padding(8.dp), contentAlignment = Alignment.Center) {
                    Text(abbreviation, color = if (enabled) ScarePrimary else ScareTextMuted,
                        style = ScareHeadingMedium.copy(fontSize = 22.sp, lineHeight = 30.8.sp))
                }
            }
        }
    }
}
