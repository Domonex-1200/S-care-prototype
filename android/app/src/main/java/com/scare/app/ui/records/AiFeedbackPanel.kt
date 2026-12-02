package com.scare.app.ui.records

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.presentation.records.AiFeedbackViewModel
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

@Composable
fun AiFeedbackPanel(viewModel: AiFeedbackViewModel, recordId: Long, modifier: Modifier = Modifier,
    manageRecord: Boolean = true, onEvidence: ((String) -> Unit)? = null) {
    if (manageRecord) DisposableEffect(viewModel, recordId) { viewModel.open(recordId); onDispose { viewModel.leave() } }
    val state by viewModel.state.collectAsState()
    Surface(modifier.fillMaxWidth().testTag("ai_feedback_panel"), color = ScareSurface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(ScareRadius.Card)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("종합 AI 피드백", color = ScarePrimary, style = ScareHeadingMedium)
            val consent = state.consent
            val evaluation = state.evaluation?.takeIf { it.recordId == recordId }
            val noViewEvidence = evaluation?.rubricVersion?.contains("-camera-") == true &&
                evaluation.viewScores.isEmpty() && evaluation.aiStatus != "READY"
            if (consent != null) {
                if (!consent.available) Text(stringResource(R.string.ai_feedback_configuration), color = ScareTextMuted)
                if (noViewEvidence || !consent.enabled && evaluation?.status in setOf("NOT_APPLICABLE", "INSUFFICIENT_MEASUREMENTS")) {
                    Text(stringResource(R.string.ai_feedback_insufficient), color = ScareTextMuted, style = ScareCaption)
                } else if (!consent.enabled) {
                    Text(stringResource(R.string.ai_feedback_consent_body), color = ScareTextMuted, style = ScareCaption)
                    ScarePrimaryButton(stringResource(R.string.ai_feedback_consent_action), viewModel::consentAndGenerate,
                        enabled = consent.available && !state.loading, modifier = Modifier.fillMaxWidth().testTag("ai_feedback_consent"))
                } else {
                    if (evaluation?.aiStatus == "READY") {
                        CoachingResult(evaluation, onEvidence)
                        if (evaluation.promptVersion in setOf("member-pose-ko-1", "member-pose-ko-2",
                                "member-pose-ko-3", "member-pose-ko-4", "member-pose-ko-5", "member-pose-ko-6",
                                "member-pose-ko-7", "member-pose-ko-8") && consent.available)
                            TextButton(onClick = viewModel::generate, enabled = !state.loading) {
                                Text("새 방식으로 받기", color = ScarePrimary)
                            }
                    } else {
                        Text(stringResource(when (evaluation?.status) {
                            "QUEUED", "RUNNING" -> R.string.ai_feedback_pending
                            "NOT_APPLICABLE", "INSUFFICIENT_MEASUREMENTS" -> R.string.ai_feedback_insufficient
                            "CONFIGURATION_REQUIRED" -> R.string.ai_feedback_configuration
                            "FAILED", "CANCELLED" -> R.string.ai_feedback_failed
                            else -> R.string.ai_feedback_ready
                        }), color = ScareTextMuted, style = ScareCaption)
                        if (evaluation?.pending != true && evaluation?.status !in setOf("NOT_APPLICABLE", "INSUFFICIENT_MEASUREMENTS"))
                            ScarePrimaryButton(stringResource(R.string.ai_feedback_generate), viewModel::generate,
                                enabled = consent.available && !state.loading, modifier = Modifier.fillMaxWidth())
                    }
                    var showSettings by rememberSaveable(recordId) { mutableStateOf(false) }
                    TextButton(onClick = { showSettings = !showSettings }, modifier = Modifier.testTag("ai_feedback_settings")) {
                        Text(if (showSettings) "AI 사용 설정 닫기" else "AI 사용 설정", color = ScareTextMuted)
                    }
                    if (showSettings) TextButton(onClick = viewModel::revoke, modifier = Modifier.testTag("ai_feedback_revoke")) {
                        Text(stringResource(R.string.ai_feedback_revoke), color = ScareTextMuted)
                    }
                }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ScarePrimary)
            state.problem?.let {
                Text(stringResource(when {
                    it.status == 401 -> R.string.ai_feedback_auth
                    it.code == "AI_RETRY_TOO_SOON" || it.status == 429 -> R.string.ai_feedback_wait
                    it.code in setOf("AIPLUS_NOT_CONFIGURED", "NOT_CONFIGURED") -> R.string.ai_feedback_configuration
                    else -> R.string.ai_feedback_read_failed
                }), color = ScareTextMuted, style = ScareCaption)
            }
            if (evaluation?.aiStatus != "READY" || state.problem != null) {
                TextButton(onClick = viewModel::refresh, enabled = !state.loading) {
                    Text(stringResource(R.string.ai_feedback_refresh), color = ScarePrimary)
                }
            }
        }
    }
}


@Composable
private fun CoachingResult(evaluation: com.scare.app.data.remote.AiFeedbackEvaluation, onEvidence: ((String) -> Unit)?) {
    val action = evaluation.feedback.firstOrNull { it.kind in setOf("NEXT_ACTION", "COACHING") }
    val strength = evaluation.feedback.firstOrNull { it.kind == "STRENGTH" }
    val observations = evaluation.feedback.filter { it.kind == "IMPROVEMENT" }
    val references = (listOfNotNull(action) + observations + listOfNotNull(strength))
        .flatMap { it.evidenceIds }.distinctBy(::coachReference)
    var showEvidence by rememberSaveable(evaluation.recordId) { mutableStateOf(false) }

    if (action != null) Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("다음 운동에서", color = ScarePrimary, style = ScareCaption)
        Text(coachingMessage(action.message), color = ScareText, style = ScareBody)
    }
    if (strength != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("잘한 점", color = ScarePrimary, style = ScareCaption)
        Text(coachingMessage(strength.message), color = ScareText, style = ScareBody)
    }
    if (action == null && strength == null && observations.isEmpty() && evaluation.summary.isNotBlank()) {
        Text(evaluation.summary, color = ScareTextMuted, style = ScareCaption)
    }

    observations.firstOrNull()?.let { observation ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("이 동작을 추천한 이유", color = ScarePrimary, style = ScareCaption)
            Text(coachingMessage(observation.message), color = ScareTextMuted, style = ScareCaption)
        }
    }
    if (onEvidence != null && references.isNotEmpty()) {
        TextButton(onClick = { showEvidence = !showEvidence }, modifier = Modifier.testTag("ai_feedback_evidence")) {
            Text(if (showEvidence) "측정 근거 닫기" else "측정 근거 보기", color = ScarePrimary)
        }
        if (showEvidence) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                references.forEach { id ->
                    coachReference(id)?.let { reference ->
                        OutlinedButton(onClick = { onEvidence(id) }) { Text(reference.label) }
                    }
                }
            }
        }
    }
}
