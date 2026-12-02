package com.scare.app.ui.exercise.live

internal data class CoachingCommand(val code: String, val severity: String, val message: Int) {
    val identity: String get() = "MEASURING/$severity/$code"
}
internal enum class SpeechAction { NONE, STOP, SPEAK }

/** Keep repetitive guidance quiet without delaying countdowns or accepted rep announcements. */
internal class SpeechRepeatGate(private val anyGapMs: Long, private val sameGapMs: Long) {
    private var lastSpokenAt: Long? = null
    private val lastByMessage = mutableMapOf<String, Long>()

    fun allows(message: String, nowMs: Long): Boolean =
        (lastSpokenAt?.let { nowMs - it >= anyGapMs } ?: true) &&
            (lastByMessage[message]?.let { nowMs - it >= sameGapMs } ?: true)

    fun record(message: String, nowMs: Long) {
        lastSpokenAt = nowMs
        lastByMessage[message] = nowMs
    }
}

/** Evidence ordering + logical dedupe only. No timer or independent exercise state machine. */
internal class CoachingSpeechPolicy(
    var lastIdentity: String? = null,
    var blockedFrame: String? = null,
    var needsFreshFrame: Boolean = false,
    var lastFrame: String? = null,
    var spokenFrame: String? = null,
    var scope: String? = null,
    val retiredScopes: MutableSet<String> = mutableSetOf()
) {
    private fun accept(frame: String?): Boolean {
        if (frame == null) return true
        val timestamp = frame.substringAfterLast('/').toLongOrNull()
        if (timestamp != null) {
            val nextScope = frame.substringBeforeLast('/', "")
            if (nextScope in retiredScopes) return false
            if (scope != null && scope != nextScope) {
                retiredScopes.add(checkNotNull(scope)); scope = nextScope
                lastFrame = frame; spokenFrame = null; lastIdentity = null
                blockedFrame = frame; needsFreshFrame = true
                return false
            }
            scope = nextScope
            val previous = lastFrame?.substringAfterLast('/')?.toLongOrNull()
            if (previous != null && timestamp < previous) return false
        }
        lastFrame = frame
        return true
    }
    fun suspendAt(frame: String?) {
        if (accept(frame)) blockedFrame = frame else blockedFrame = lastFrame
        needsFreshFrame = true
        lastIdentity = null
    }
    fun update(command: CoachingCommand?, frame: String?, allowed: Boolean, ready: Boolean): SpeechAction {
        if (!allowed) {
            val stop = lastIdentity != null
            suspendAt(frame)
            return if (stop) SpeechAction.STOP else SpeechAction.NONE
        }
        val beforeScope = scope
        val wasSpeaking = lastIdentity != null
        if (!accept(frame)) return if (beforeScope != scope && wasSpeaking) SpeechAction.STOP else SpeechAction.NONE
        if (needsFreshFrame) {
            if (frame == null || frame == blockedFrame) return SpeechAction.NONE
            needsFreshFrame = false
        }
        if (command == null) {
            val stop = lastIdentity != null
            lastIdentity = null
            return if (stop) SpeechAction.STOP else SpeechAction.NONE
        }
        if (!ready || frame == null || frame == spokenFrame || command.identity == lastIdentity) return SpeechAction.NONE
        lastIdentity = command.identity
        spokenFrame = frame
        return SpeechAction.SPEAK
    }
}
