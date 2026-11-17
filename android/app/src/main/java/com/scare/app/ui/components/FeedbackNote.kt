package com.scare.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSurface
import com.scare.app.ui.theme.ScareTextMuted

/** Caller supplies resource-mapped copy and severity; this component creates no analysis feedback. */
@Composable
fun FeedbackNote(title: String, message: String, modifier: Modifier = Modifier,
    severity: ScareVisualTone = ScareVisualTone.Preparing) {
    Surface(modifier.heightIn(min = 90.dp).semantics(mergeDescendants = true) {},
        color = ScareSurface, shape = RoundedCornerShape(ScareRadius.CompactCard)) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = severity.contentColor(),
                style = ScareCaption.copy(fontSize = 13.sp, lineHeight = 18.2.sp, fontWeight = FontWeight.Bold))
            Text(message, color = ScareTextMuted, style = ScareCaption)
        }
    }
}
