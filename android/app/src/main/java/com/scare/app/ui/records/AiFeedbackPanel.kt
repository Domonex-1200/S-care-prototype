package com.scare.app.ui.records

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.presentation.records.AiFeedbackViewModel
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

@Composable
fun AiFeedbackPanel(viewModel: AiFeedbackViewModel, recordId: Long, modifier: Modifier = Modifier) {
    DisposableEffect(viewModel, recordId) { viewModel.open(recordId); onDispose { viewModel.leave() } }
    val state by viewModel.state.collectAsState()
    Surface(modifier.fillMaxWidth().testTag("ai_feedback_panel"), color = ScareSurface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(ScareRadius.Card)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.ai_feedback_title), color = ScarePrimary, style = ScareHeadingMedium)
            val consent = state.consent
            val evaluation = state.evaluation
            if (consent != null) {
                Text(stringResource(R.string.ai_feedback_model, evaluation?.model ?: consent.model), color = ScareTextMuted, style = ScareCaption)
                if (!consent.available) Text(stringResource(R.string.ai_feedback_configuration), color = ScareTextMuted)
                if (!consent.enabled) {
                    Text(stringResource(R.string.ai_feedback_consent_body), color = ScareTextMuted, style = ScareCaption)
                    ScarePrimaryButton(stringResource(R.string.ai_feedback_consent_action), viewModel::consentAndGenerate,
                        enabled = consent.available && !state.loading, modifier = Modifier.fillMaxWidth().testTag("ai_feedback_consent"))
                } else {
                    if (evaluation?.aiStatus == "READY") {
                        evaluation.pilotScore?.let { Text(stringResource(R.string.ai_feedback_pilot_score, it), color = ScareTextMuted) }
                        Text(evaluation.summary, color = ScareText, style = ScareCaption)
                        evaluation.feedback.forEach { Text(it.message, color = ScareText, style = ScareCaption) }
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
                    TextButton(onClick = viewModel::revoke, modifier = Modifier.testTag("ai_feedback_revoke")) {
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
            TextButton(onClick = viewModel::refresh, enabled = !state.loading) {
                Text(stringResource(R.string.ai_feedback_refresh), color = ScarePrimary)
            }
        }
    }
}
