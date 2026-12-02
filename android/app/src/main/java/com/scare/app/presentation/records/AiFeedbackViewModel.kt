package com.scare.app.presentation.records

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class AiFeedbackUiState(val recordId: Long? = null, val loading: Boolean = false,
    val consent: AiFeedbackConsent? = null, val evaluation: AiFeedbackEvaluation? = null,
    val problem: AiFeedbackResult.Failure? = null)

class AiFeedbackViewModel(private val repository: AiFeedbackRepository,
    private val requestScope: CoroutineScope? = null, private val pollDelayMs: Long = 5000) : ViewModel() {
    private val mutable = MutableStateFlow(AiFeedbackUiState())
    val state = mutable.asStateFlow()
    private var generation = 0L
    private var job: Job? = null
    fun open(id: Long, generateOnCompletion: Boolean = false) {
        require(id > 0)
        leave(); mutable.value = AiFeedbackUiState(recordId = id)
        load(generateOnCompletion)
    }
    fun leave() { generation++; job?.cancel(); mutable.value = AiFeedbackUiState() }
    fun refresh() = load(false)

    private fun load(generateOnCompletion: Boolean) = perform { id ->
        var consentFailure: AiFeedbackResult.Failure? = null
        when (val result = repository.consent()) {
            is AiFeedbackResult.Failure -> {
                if (result.status == 401) {
                    mutable.value = state.value.copy(problem = result)
                    return@perform
                }
                consentFailure = result
            }
            is AiFeedbackResult.Content -> {
                mutable.value = state.value.copy(consent = result.value)
            }
        }
        observe(id, false, generateOnCompletion)
        if (state.value.problem == null && consentFailure != null)
            mutable.value = state.value.copy(problem = consentFailure)
    }
    fun consentAndGenerate() {
        val consent = state.value.consent ?: return
        if (!consent.available) return
        perform { id ->
            when (val result = repository.consent(true, consent.policyVersion)) {
                is AiFeedbackResult.Failure -> mutable.value = state.value.copy(problem = result)
                is AiFeedbackResult.Content -> {
                    mutable.value = state.value.copy(consent = result.value)
                    observe(id, true)
                }
            }
        }
    }
    fun generate() { if (state.value.consent?.enabled == true) perform { observe(it, true) } }
    fun revoke() {
        val consent = state.value.consent ?: return
        // Revoke must be available while polling, so cancel the read before dispatching the update.
        job?.cancel(); generation++
        mutable.value = state.value.copy(loading = false, evaluation = null)
        perform { _ ->
            when (val result = repository.consent(false, consent.policyVersion)) {
                is AiFeedbackResult.Failure -> mutable.value = state.value.copy(problem = result)
                is AiFeedbackResult.Content -> mutable.value = state.value.copy(consent = result.value, evaluation = null)
            }
        }
    }
    private fun perform(action: suspend (Long) -> Unit) {
        val id = state.value.recordId ?: return
        if (state.value.loading) return
        val attempt = ++generation
        mutable.value = state.value.copy(loading = true, problem = null)
        job = (requestScope ?: viewModelScope).launch {
            try { action(id) }
            finally { if (generation == attempt) mutable.value = state.value.copy(loading = false) }
        }
    }
    private suspend fun observe(id: Long, generate: Boolean, generateOnCompletion: Boolean = false) {
        var result = repository.evaluation(id, generate)
        var autoRequest = generateOnCompletion
        var polls = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            when (val current = result) {
                is AiFeedbackResult.Failure -> { mutable.value = state.value.copy(problem = current); return }
                is AiFeedbackResult.Content -> {
                    val previous = state.value.evaluation?.takeIf { it.recordId == id }
                    val value = if (current.value.sets.isEmpty() && previous != null && previous.sets.isNotEmpty())
                        current.value.copy(sets = previous.sets, pilotScore = previous.pilotScore, rubricVersion = previous.rubricVersion,
                            viewScores = previous.viewScores)
                    else current.value
                    mutable.value = state.value.copy(evaluation = value)
                    val consent = state.value.consent
                    val hasScoredSet = value.pilotScore != null || value.viewScores.isNotEmpty() || value.sets.any { it.score != null }
                    if (autoRequest && consent?.enabled == true && consent.available &&
                        hasScoredSet && value.status in setOf("CONSENT_REQUIRED", "AWAITING_RULE_APPROVAL")) {
                        autoRequest = false
                        result = repository.evaluation(id, true)
                        continue
                    }
                    if (!value.pending || polls++ >= 120) return
                    // Scores can be present even when external AI needs explicit consent.
                    if (consent?.enabled != true && value.pilotScore != null) return
                }
            }
            delay(pollDelayMs)
            result = repository.evaluation(id)
        }
    }
    override fun onCleared() { leave(); super.onCleared() }
}
