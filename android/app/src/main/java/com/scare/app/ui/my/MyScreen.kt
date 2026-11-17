package com.scare.app.ui.my

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.components.ScareBottomBar
import com.scare.app.ui.components.ScareBottomTab
import com.scare.app.ui.theme.*

/** Profile card slot preserves standalone fixtures. Only injected user-info/logout actions are enabled; standalone fixtures remain disabled. */
@Composable
fun MyScreen(onHome: () -> Unit, onExercises: () -> Unit, modifier: Modifier = Modifier, onOpenRecords: (() -> Unit)? = null, profileContent: (@Composable () -> Unit)? = null, onEditProfile: (() -> Unit)? = null, onLogout: (() -> Unit)? = null, onChangePassword: (() -> Unit)? = null, onWithdraw: (() -> Unit)? = null,
    onBody: (() -> Unit)? = null, onGoals: (() -> Unit)? = null, onSettings: (() -> Unit)? = null) {
    Surface(modifier, color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 20.dp, bottom = ScareSpacing.Medium).testTag("my_content"),
                verticalArrangement = Arrangement.spacedBy(15.dp)) {
                Text(stringResource(R.string.my_eyebrow), color = ScarePrimary,
                    style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                Text(stringResource(R.string.my_title), color = ScareText,
                    style = ScareHeadingLarge.copy(fontSize = 27.sp, lineHeight = 37.8.sp))
                Text(stringResource(R.string.my_subtitle), color = ScareTextMuted, style = ScareCaption)
                Surface(Modifier.fillMaxWidth().testTag("my_profile"), color = ScareSurface,
                    shape = RoundedCornerShape(ScareRadius.Card)) {
                    Column(Modifier.heightIn(min = 130.dp).padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (profileContent != null) profileContent() else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Surface(Modifier.size(50.dp).clearAndSetSemantics {}, color = ScareSurfaceRaised, shape = CircleShape) {
                                    Box(contentAlignment = Alignment.Center) { Text("◯", color = ScarePrimary, fontSize = 24.sp) }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(stringResource(R.string.my_profile_title), color = ScareText,
                                        style = ScareHeadingMedium.copy(fontSize = 18.sp, lineHeight = 25.2.sp))
                                    Text(stringResource(R.string.my_profile_account), color = ScareTextMuted,
                                        style = ScareCaption.copy(fontSize = 11.sp))
                                }
                            }
                            Text(stringResource(R.string.my_profile_notice), color = ScareTextMuted,
                                style = ScareCaption.copy(fontSize = 11.sp))
                        }
                    }
                }
                Text(stringResource(R.string.my_management_title), color = ScareText,
                    style = ScareHeadingMedium.copy(fontSize = 17.sp, lineHeight = 23.8.sp))
                listOf(
                    Triple(R.string.my_user_title, R.string.my_user_subtitle, "user"),
                    Triple(R.string.my_body_title, R.string.my_body_subtitle, "body"),
                    Triple(R.string.my_goal_title, R.string.my_goal_subtitle, "goal"),
                    Triple(R.string.my_settings_title, R.string.my_settings_subtitle, "settings")
                ).forEach { (title, subtitle, tag) ->
                    val action = when (tag) { "user" -> onEditProfile; "body" -> onBody; "goal" -> onGoals; else -> onSettings }
                    ProfileMenuRow(stringResource(title), stringResource(subtitle), enabled = action != null,
                        onClick = { action?.invoke() }, modifier = Modifier.testTag("my_menu_$tag"))
                }
                ProfileMenuRow(stringResource(R.string.password_change_title), stringResource(R.string.password_change_subtitle),
                    enabled = onChangePassword != null, onClick = { onChangePassword?.invoke() },
                    modifier = Modifier.testTag("my_change_password"))
                ProfileMenuRow(stringResource(R.string.withdrawal_title), stringResource(R.string.withdrawal_menu_subtitle),
                    enabled = onWithdraw != null, onClick = { onWithdraw?.invoke() }, modifier = Modifier.testTag("my_withdrawal"))
                Surface(onClick = { onLogout?.invoke() }, enabled = onLogout != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 51.dp).testTag("my_logout"),
                    color = ScareSurfaceRaised, shape = RoundedCornerShape(ScareRadius.Control)) {
                    Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.my_logout), color = ScareText,
                            style = ScareBody.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
            ScareBottomBar(ScareBottomTab.My, onTabSelected = {
                when (it) {
                    ScareBottomTab.Home -> onHome()
                    ScareBottomTab.Exercise -> onExercises()
                    ScareBottomTab.Records -> onOpenRecords?.invoke()
                    else -> Unit
                }
            }, enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise, ScareBottomTab.My) +
                (if (onOpenRecords != null) setOf(ScareBottomTab.Records) else emptySet()),
                modifier = Modifier.fillMaxWidth().testTag("my_bottom_bar"), windowInsets = WindowInsets(0, 0, 0, 0))
        }
    }
}

/** Figma Profile Menu Row: visual content and action semantics only. */
@Composable
internal fun ProfileMenuRow(title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier) {
    Surface(onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 74.dp), color = ScareSurface,
        shape = RoundedCornerShape(ScareRadius.CompactCard)) {
        Row(Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, color = ScareText, style = ScareBody.copy(fontWeight = FontWeight.Bold))
                Text(subtitle, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
            }
            Surface(Modifier.size(40.dp).clearAndSetSemantics {}, color = ScareSurfaceRaised,
                shape = RoundedCornerShape(12.dp)) {
                Box(contentAlignment = Alignment.Center) { Text("›", color = ScarePrimary, fontSize = 23.sp) }
            }
        }
    }
}
