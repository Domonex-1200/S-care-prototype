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
    fun open(id: Long) {
        require(id > 0)
        leave(); mutable.value = AiFeedbackUiState(recordId = id)
        refresh()
    }
    fun leave() { generation++; job?.cancel(); mutable.value = AiFeedbackUiState() }
    fun refresh() = perform { id ->
        when (val result = repository.consent()) {
            is AiFeedbackResult.Failure -> mutable.value = state.value.copy(problem = result)
            is AiFeedbackResult.Content -> {
                mutable.value = state.value.copy(consent = result.value)
                observe(id, false)
            }
        }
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
    private suspend fun observe(id: Long, generate: Boolean) {
        var result = repository.evaluation(id, generate)
        var polls = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            when (val current = result) {
                is AiFeedbackResult.Failure -> { mutable.value = state.value.copy(problem = current); return }
                is AiFeedbackResult.Content -> {
                    mutable.value = state.value.copy(evaluation = current.value)
                    if (!current.value.pending || state.value.consent?.enabled != true || polls++ >= 120) return
                }
            }
            delay(pollDelayMs)
            result = repository.evaluation(id)
        }
    }
    override fun onCleared() { leave(); super.onCleared() }
}
