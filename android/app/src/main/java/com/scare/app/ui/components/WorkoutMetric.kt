package com.scare.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareHeadingMedium
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSurface
import com.scare.app.ui.theme.ScareText
import com.scare.app.ui.theme.ScareTextMuted

@Composable
fun WorkoutMetric(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(modifier.heightIn(min = 90.dp).semantics(mergeDescendants = true) {},
        color = ScareSurface, shape = RoundedCornerShape(ScareRadius.CompactCard)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
            Text(value, color = ScareText, style = ScareHeadingMedium.copy(fontSize = 23.sp, lineHeight = 32.2.sp))
            Text(label, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp))
        }
    }
}
