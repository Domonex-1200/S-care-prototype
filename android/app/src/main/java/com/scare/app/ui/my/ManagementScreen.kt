package com.scare.app.ui.my

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.presentation.my.MyProfileStatus
import com.scare.app.presentation.my.MyProfileViewModel
import com.scare.app.ui.components.ScareBottomBar
import com.scare.app.ui.components.ScareBottomTab
import com.scare.app.ui.components.ExerciseListCard
import com.scare.app.ui.theme.*

private enum class ManagementFeature(val title: String, val subtitle: String) {
    BODY("신체 정보", "몸무게·근육량·체지방률 측정값을 기록해요."),
    TREND("신체 변화 그래프", "몸무게·근육량·체지방률의 기간별 변화를 봐요."),
    MEALS("식단 관리", "한 끼 추천, 식사 기록, 주간 식단 조정을 이용해요.")
}

@Composable
internal fun ManagementScreen(viewModel: MyProfileViewModel, onHome: () -> Unit,
    onExercises: () -> Unit, onRecords: () -> Unit, onMy: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    val revision by viewModel.authRevision.collectAsState()
    var feature by rememberSaveable(revision) { mutableStateOf<ManagementFeature?>(null) }
    DisposableEffect(viewModel) {
        viewModel.enter()
        onDispose { viewModel.leave() }
    }
    val profile = state.profile.takeIf { state.authRevision == revision }
    val body = viewModel.bodyMeasurements
    val meals = viewModel.mealDiary
    val selected = feature
    if (profile != null && selected != null) {
        val edit = state.edit
        if (edit != null) {
            ProfileEditScreen(profile, edit, viewModel::changeNickname, viewModel::changeGender,
                viewModel::changeHeight, viewModel::changeWeight, viewModel::changeBirthDate,
                viewModel::saveEdit, viewModel::cancelEdit, onHome, onExercises, onRecords, modifier,
                selectedTab = ScareBottomTab.Management)
        } else if (selected == ManagementFeature.MEALS && meals != null) {
            key(profile.id, revision) {
                MealPlanningScreen(profile.id, revision, body, diaryRepository = meals,
                    onBack = { feature = null }, modifier = modifier)
            }
        } else if (selected != ManagementFeature.MEALS && body != null) {
            key(profile.id, revision, selected) {
                BodyMeasurementsScreen(profile.id, revision, body, profile.height?.toString(),
                    onBack = { feature = null }, onEditProfile = viewModel::beginBodyEdit, modifier = modifier,
                    startOnTrend = selected == ManagementFeature.TREND)
            }
        }
        return
    }

    BackHandler(onBack = onHome)
    Surface(modifier.fillMaxSize().testTag("management_root"), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 20.dp, bottom = ScareSpacing.Medium),
                verticalArrangement = Arrangement.spacedBy(ScareSpacing.Medium)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.management_eyebrow), color = ScarePrimary,
                        style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp, fontWeight = FontWeight.Bold))
                    Text(stringResource(R.string.scare_tab_management), color = ScareText,
                        style = ScareHeadingLarge.copy(fontSize = 26.sp, lineHeight = 36.4.sp))
                }
                if (profile == null) {
                    if (state.authRevision == revision && state.status == MyProfileStatus.ERROR) {
                        Text("계정 정보를 불러오지 못했어요.", color = ScareTextMuted)
                        TextButton(viewModel::refresh) { Text("다시 불러오기") }
                    } else {
                        CircularProgressIndicator(color = ScarePrimary)
                    }
                }
                ManagementFeature.entries.forEach { item ->
                    val available = profile != null && if (item == ManagementFeature.MEALS) meals != null else body != null
                    ExerciseListCard(item.title, item.subtitle, abbreviation = "›", enabled = available,
                        onClick = { feature = item },
                        modifier = Modifier.fillMaxWidth().testTag("manage_${item.name.lowercase()}"))
                }
            }
            ScareBottomBar(ScareBottomTab.Management, { tab ->
                when (tab) {
                    ScareBottomTab.Home -> onHome()
                    ScareBottomTab.Exercise -> onExercises()
                    ScareBottomTab.Records -> onRecords()
                    ScareBottomTab.My -> onMy()
                    else -> Unit
                }
            }, enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise, ScareBottomTab.Records, ScareBottomTab.My),
                modifier = Modifier.fillMaxWidth(), windowInsets = WindowInsets(0, 0, 0, 0))
        }
    }
}
