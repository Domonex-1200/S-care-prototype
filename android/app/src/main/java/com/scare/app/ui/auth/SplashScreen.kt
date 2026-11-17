package com.scare.app.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.theme.*

/** Static branding specimen: the three segments are decorative, never bootstrap progress. */
@Composable
fun SplashScreen(modifier: Modifier = Modifier) {
    Surface(modifier.testTag("auth_splash"), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
                Surface(Modifier.sizeIn(minWidth = 118.dp, minHeight = 118.dp).clearAndSetSemantics {},
                    color = ScarePrimary, shape = RoundedCornerShape(30.dp)) {
                    Box(Modifier.padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.auth_emblem), color = ScareBackground,
                            style = ScareHeadingLarge.copy(fontSize = 73.sp, lineHeight = 102.2.sp))
                    }
                }
                Text(stringResource(R.string.auth_brand), color = ScareText, textAlign = TextAlign.Center,
                    style = ScareHeadingLarge.copy(fontSize = 37.sp, lineHeight = 51.8.sp))
                Text(stringResource(R.string.auth_motto), color = ScarePrimary, textAlign = TextAlign.Center,
                    style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                Text(stringResource(R.string.auth_tagline), color = ScareTextMuted,
                    textAlign = TextAlign.Center, style = ScareCaption)
                Row(Modifier.testTag("auth_splash_ornament").clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { index ->
                        Surface(Modifier.size(width = 17.dp, height = 4.dp).testTag("auth_splash_segment_$index"),
                            color = if (index == 0) ScarePrimary else ScareSurfaceRaised,
                            shape = RoundedCornerShape(3.dp)) {}
                    }
                }
            }
            Text(stringResource(R.string.auth_splash_footer), color = ScareTextMuted,
                textAlign = TextAlign.Center, style = ScareCaption)
        }
    }
}
