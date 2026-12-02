package com.scare.app.ui.exercise

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

@Composable
fun ExerciseDetailScreen(exerciseType: ExerciseType, onBack: () -> Unit, onContinue: () -> Unit,
    modifier: Modifier = Modifier) {
    Surface(modifier, color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("exercise_detail_content"),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ExercisePageHeading(stringResource(R.string.exercise_detail_title), onBack)
                Surface(color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
                    Column(Modifier.fillMaxWidth().heightIn(min = 172.dp).padding(17.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.exercise_detail_eyebrow), color = ScarePrimary,
                                style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                            Text(stringResource(R.string.exercise_detail_index, exerciseType.ordinal + 1),
                                color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
                        }
                        Text(stringResource(exerciseTitleResource(exerciseType)), color = ScareText,
                            style = ScareHeadingLarge.copy(fontSize = 29.sp))
                        Text(if (exerciseType == ExerciseType.SQUAT) stringResource(R.string.exercise_squat_detail_metadata)
                            else stringResource(exerciseDescriptionResource(exerciseType)),
                            color = ScareTextMuted, style = ScareCaption.copy(fontSize = 13.sp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(stringResource(R.string.exercise_detail_encouragement), Modifier.weight(1f),
                                color = ScareText, style = ScareCaption)
                            Surface(color = ScareSurfaceRaised, shape = RoundedCornerShape(12.dp)) {
                                Box(Modifier.sizeIn(minWidth = 55.dp, minHeight = 43.dp).padding(8.dp),
                                    contentAlignment = Alignment.Center) {
                                    Text(when (exerciseType) { ExerciseType.SQUAT -> "SQ"; ExerciseType.LUNGE -> "LU"
                                        ExerciseType.PUSH_UP -> "PU"; ExerciseType.PLANK -> "PL" },
                                        color = ScarePrimary, style = ScareHeadingMedium.copy(fontSize = 20.sp))
                                }
                            }
                        }
                    }
                }
                ExerciseInfoCard(stringResource(R.string.exercise_detail_camera_title),
                    stringResource(exerciseCameraViewsResource(exerciseType)), stringResource(exerciseCameraGuideResource(exerciseType)))
                MuscleDiagram(exerciseType)
                Text(stringResource(R.string.exercise_detail_instructions), color = ScareText,
                    style = ScareHeadingMedium.copy(fontSize = 17.sp))
                Surface(Modifier.testTag("exercise_detail_steps"), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        exerciseStepResources(exerciseType).forEachIndexed { index, resource ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(color = ScareSurfaceRaised, shape = RoundedCornerShape(11.dp)) {
                                    Box(Modifier.sizeIn(minWidth = 36.dp, minHeight = 36.dp).padding(6.dp),
                                        contentAlignment = Alignment.Center) {
                                        Text("0${index + 1}", color = ScarePrimary,
                                            style = ScareCaption.copy(fontWeight = FontWeight.Bold))
                                    }
                                }
                                Text(stringResource(resource), Modifier.weight(1f).testTag("exercise_guide_step_${index + 1}"), color = ScareText, style = ScareCaption)
                            }
                        }
                    }
                }
                ExerciseInfoCard(stringResource(R.string.exercise_detail_safety_title),
                    stringResource(R.string.exercise_detail_safety_body),
                    detail = exerciseCautionResource(exerciseType)?.let { stringResource(it) }, warning = true)
            }
            ScarePrimaryButton(stringResource(R.string.exercise_prepare), onContinue,
                Modifier.fillMaxWidth().testTag("exercise_detail_continue"))
        }
    }
}

@Composable
private fun MuscleDiagram(type: ExerciseType) {
    val (image, muscles) = when (type) {
        ExerciseType.SQUAT -> R.drawable.muscle_squat to "허벅지 앞·안쪽, 엉덩이, 허벅지 뒤"
        ExerciseType.LUNGE -> R.drawable.muscle_lunge to "허벅지 앞·뒤, 엉덩이와 골반 옆"
        ExerciseType.PUSH_UP -> R.drawable.muscle_push_up to "가슴, 어깨 앞, 팔 뒤, 배와 갈비뼈 옆"
        ExerciseType.PLANK -> R.drawable.muscle_plank to "배와 옆구리, 등, 어깨 앞"
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(ScareRadius.Card), color = ScareSurface) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Column(Modifier.padding(horizontal = 15.dp, vertical = 11.dp)) {
                Text("주요 사용 근육", color = ScareText, style = ScareHeadingMedium)
                Text(muscles, color = ScareTextMuted, style = ScareCaption)
            }
            Image(painterResource(image), contentDescription = "앞면과 뒷면 근육 그림. $muscles",
                modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).testTag("exercise_muscle_diagram"))
        }
    }
}

@Composable
internal fun ExercisePageHeading(title: String, onBack: () -> Unit) {
    val back = stringResource(R.string.exercise_back)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        IconButton(onBack, Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .testTag("exercise_page_back").semantics { contentDescription = back }) {
            Text("←", color = ScareText, style = ScareHeadingMedium.copy(fontSize = 23.sp))
        }
        Text(title, color = ScareText, style = ScareHeadingMedium)
    }
}

@Composable
internal fun ExerciseInfoCard(title: String, body: String, detail: String? = null, warning: Boolean = false) {
    Surface(Modifier.fillMaxWidth().heightIn(min = if (detail != null) 104.dp else 0.dp),
        color = ScareSurfaceRaised, shape = RoundedCornerShape(ScareRadius.CompactCard)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = if (warning) ScareWarning else ScarePrimary,
                style = ScareCaption.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
            Text(body, color = if (detail == null) ScareTextMuted else ScareText,
                style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp))
            if (detail != null) Text(detail, color = ScareTextMuted,
                style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp))
        }
    }
}

internal fun exerciseTitleResource(type: ExerciseType): Int = when (type) {
    ExerciseType.SQUAT -> R.string.exercise_squat_title
    ExerciseType.LUNGE -> R.string.exercise_lunge_title
    ExerciseType.PUSH_UP -> R.string.exercise_pushup_title
    ExerciseType.PLANK -> R.string.exercise_plank_title
}

private fun exerciseDescriptionResource(type: ExerciseType): Int = when (type) {
    ExerciseType.SQUAT -> R.string.exercise_squat_description
    ExerciseType.LUNGE -> R.string.exercise_lunge_description
    ExerciseType.PUSH_UP -> R.string.exercise_pushup_description
    ExerciseType.PLANK -> R.string.exercise_plank_description
}

/** Resource-only mapping; all exercises use the same three-step layout. */
internal fun exerciseStepResources(type: ExerciseType): List<Int> = when (type) {
    ExerciseType.SQUAT -> listOf(R.string.exercise_squat_step_one, R.string.exercise_squat_step_two, R.string.exercise_squat_step_three)
    ExerciseType.LUNGE -> listOf(R.string.exercise_lunge_step_one, R.string.exercise_lunge_step_two, R.string.exercise_lunge_step_three)
    ExerciseType.PUSH_UP -> listOf(R.string.exercise_pushup_step_one, R.string.exercise_pushup_step_two, R.string.exercise_pushup_step_three)
    ExerciseType.PLANK -> listOf(R.string.exercise_plank_step_one, R.string.exercise_plank_step_two, R.string.exercise_plank_step_three)
}

private fun exerciseCautionResource(type: ExerciseType): Int? = when (type) {
    ExerciseType.SQUAT -> null // Preserve the existing squat safety card.
    ExerciseType.LUNGE -> R.string.exercise_lunge_caution
    ExerciseType.PUSH_UP -> R.string.exercise_pushup_caution
    ExerciseType.PLANK -> R.string.exercise_plank_caution
}
