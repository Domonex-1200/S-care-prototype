package com.scare.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.my.LocalProfilePhoto
import com.scare.app.ui.my.ProfilePhotoImage
import com.scare.app.ui.theme.ScareBackground
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareTextMuted

/** Visual tabs, not application destinations. Parent owns all enabled tabs and navigation. */
enum class ScareBottomTab { Home, Exercise, Management, Records, AiCoach, My }

/** App root supplies this only while navigation cannot discard a running workout. */
val LocalAiCoachNavigation = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }
internal val LocalManagementNavigation = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun ScareBottomBar(selectedTab: ScareBottomTab?, onTabSelected: (ScareBottomTab) -> Unit,
    modifier: Modifier = Modifier, enabledTabs: Set<ScareBottomTab> = emptySet(),
    windowInsets: WindowInsets = WindowInsets.navigationBars) {
    val aiNavigation = LocalAiCoachNavigation.current
    val manageNavigation = LocalManagementNavigation.current
    val profilePhoto = LocalProfilePhoto.current
    Surface(modifier, color = ScareBackground) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(windowInsets).height(IntrinsicSize.Min).selectableGroup(),
            horizontalArrangement = Arrangement.SpaceBetween) {
            ScareBottomTab.entries.filter { it != ScareBottomTab.Management || manageNavigation != null ||
                selectedTab == ScareBottomTab.Management }.forEach { tab ->
                val selected = selectedTab == tab
                val label = stringResource(when (tab) {
                    ScareBottomTab.Home -> R.string.scare_tab_home
                    ScareBottomTab.Exercise -> R.string.scare_tab_exercise
                    ScareBottomTab.Management -> R.string.scare_tab_management
                    ScareBottomTab.Records -> R.string.scare_tab_records
                    ScareBottomTab.AiCoach -> R.string.scare_tab_ai_coach
                    ScareBottomTab.My -> R.string.scare_tab_my
                })
                val glyph = when (tab) {
                    ScareBottomTab.Home -> "⌂"
                    ScareBottomTab.Exercise -> "◆"
                    ScareBottomTab.Management -> "▦"
                    ScareBottomTab.Records -> "▤"
                    ScareBottomTab.AiCoach -> "✦"
                    ScareBottomTab.My -> "◯"
                }
                val color = if (selected) ScarePrimary else ScareTextMuted
                val rootAction = when (tab) {
                    ScareBottomTab.AiCoach -> aiNavigation
                    ScareBottomTab.Management -> manageNavigation
                    else -> null
                }
                val enabled = if (tab == ScareBottomTab.Management) rootAction != null
                    else tab in enabledTabs || rootAction != null
                Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 62.dp).testTag("scare_tab_${tab.name}")
                    .selectable(selected = selected, enabled = enabled, role = Role.Tab,
                        onClick = { if (rootAction != null) rootAction() else onTabSelected(tab) })
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Top) {
                    Box(Modifier.heightIn(min = 24.dp), contentAlignment = Alignment.Center) {
                        if (tab == ScareBottomTab.My && profilePhoto != null) {
                            ProfilePhotoImage(profilePhoto, Modifier.size(22.dp).testTag("my_tab_profile_photo"))
                        } else {
                            Text(glyph, color = color, fontSize = 18.sp, modifier = Modifier.clearAndSetSemantics {})
                        }
                    }
                    Text(label, color = color, textAlign = TextAlign.Center, style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp, lineBreak = LineBreak.Heading, localeList = LocaleList("ko-KR"),
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal))
                }
            }
        }
    }
}
