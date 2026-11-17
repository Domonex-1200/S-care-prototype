package com.scare.app.data.settings

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

interface VoiceSettingsStorage {
    fun readEnabled(): Boolean
    fun writeEnabled(enabled: Boolean): Boolean
}
data class VoiceSettingsState(val enabled: Boolean = false, val loaded: Boolean = false, val storageFailed: Boolean = false)

/** One ordered IO worker. A user's OFF applies in memory before persistence completes. */
class VoiceCoachingSettings(private val storage: VoiceSettingsStorage, scope: CoroutineScope) {
    private data class Write(val revision: Long, val enabled: Boolean)
    private val mutable = MutableStateFlow(VoiceSettingsState())
    val state = mutable.asStateFlow()
    private val writes = Channel<Write>(Channel.UNLIMITED)
    private var revision = 0L
    private val worker = scope.launch {
        val initial = try { VoiceSettingsState(storage.readEnabled(), true) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { VoiceSettingsState(false, true, true) }
        synchronized(this@VoiceCoachingSettings) { mutable.value = initial }
        for (write in writes) {
            val saved = try { storage.writeEnabled(write.enabled) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { false }
            synchronized(this@VoiceCoachingSettings) {
                if (revision == write.revision) mutable.value = state.value.copy(storageFailed = !saved)
            }
        }
    }
    @Synchronized
    fun setEnabled(enabled: Boolean) {
        if (!state.value.loaded) return
        revision++
        mutable.value = state.value.copy(enabled = enabled)
        if (!writes.trySend(Write(revision, enabled)).isSuccess)
            mutable.value = state.value.copy(storageFailed = true)
    }
    fun close() { writes.close(); worker.cancel() }
}
