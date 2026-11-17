package com.scare.app.ui.exercise.live

import org.junit.Assert.*
import org.junit.Test

class CoachingSpeechPolicyTest {
    private val errorA = CoachingCommand("A", "ERROR", 1)
    private val errorB = CoachingCommand("B", "ERROR", 2)
    @Test fun sameErrorAcrossFramesAndRefreshSpeaksOnce() {
        val policy = CoachingSpeechPolicy()
        assertEquals(SpeechAction.SPEAK, policy.update(errorA, "1", true, true))
        repeat(100) { assertEquals(SpeechAction.NONE, policy.update(errorA, "$it", true, true)) }
    }
    @Test fun newErrorAndSeverityChangeSpeakWithoutTimer() {
        val policy = CoachingSpeechPolicy()
        assertEquals(SpeechAction.SPEAK, policy.update(errorA.copy(severity = "WARNING"), "1", true, true))
        assertEquals(SpeechAction.SPEAK, policy.update(errorA, "2", true, true))
        assertEquals(SpeechAction.SPEAK, policy.update(errorB, "3", true, true))
    }
    @Test fun neutralOrUnknownHasNoSpeechAndEndsPreviousUtterance() {
        val policy = CoachingSpeechPolicy()
        assertEquals(SpeechAction.NONE, policy.update(null, "1", true, true))
        policy.update(errorA, "2", true, true)
        assertEquals(SpeechAction.STOP, policy.update(null, "3", true, true))
        assertEquals(SpeechAction.NONE, policy.update(null, "4", true, true))
    }
    @Test fun inactiveStatesStopOnceAndRequireANewAnalysisFrame() {
        for (state in listOf("PAUSED", "RESTING", "EXIT", "FINISHED", "TRACKING_LOST", "BACKGROUND")) {
            val policy = CoachingSpeechPolicy()
            policy.update(errorA, state, true, true)
            assertEquals(SpeechAction.STOP, policy.update(null, state, false, true))
            assertEquals(SpeechAction.NONE, policy.update(null, state, false, true))
            assertEquals(SpeechAction.NONE, policy.update(errorA, state, true, true))
            assertEquals(SpeechAction.SPEAK, policy.update(errorA, "$state/fresh", true, true))
        }
    }
    @Test fun initializationWaitUsesOnlyLatestCommandAndFailureNeverSpeaks() {
        val policy = CoachingSpeechPolicy()
        assertEquals(SpeechAction.NONE, policy.update(errorA, "1", true, false))
        assertEquals(SpeechAction.NONE, policy.update(errorB, "2", true, false))
        assertEquals(SpeechAction.SPEAK, policy.update(errorB, "2", true, true))
    }
    @Test fun restoredLogicalIdentityDoesNotReplayAfterRecreation() {
        val policy = CoachingSpeechPolicy()
        policy.update(errorA, "1", true, true)
        val restored = CoachingSpeechPolicy(policy.lastIdentity, policy.blockedFrame, policy.needsFreshFrame)
        assertEquals(SpeechAction.NONE, restored.update(errorA, "2", true, true))
    }
    @Test fun foregroundReturnBlocksEvenTheLatestBackgroundResultUntilNewInput() {
        val policy = CoachingSpeechPolicy()
        policy.update(errorA, "1", true, true)
        policy.suspendAt("1")
        policy.update(errorB, "2", false, true)
        policy.suspendAt("2")
        assertEquals(SpeechAction.NONE, policy.update(errorB, "2", true, true))
        assertEquals(SpeechAction.SPEAK, policy.update(errorB, "3", true, true))
    }
    @Test fun restoredOldBarrierMustBeReanchoredToTheNewCompositionsCurrentEvidence() {
        val policy = CoachingSpeechPolicy()
        assertEquals(SpeechAction.SPEAK, policy.update(errorA, "F1", true, true))
        policy.suspendAt("F1")
        val restored = CoachingSpeechPolicy(policy.lastIdentity, policy.blockedFrame, policy.needsFreshFrame)
        // F2 has already arrived in retained presentation state when the resource attaches.
        restored.suspendAt("F2")
        repeat(5) { assertEquals(SpeechAction.NONE, restored.update(errorA, "F2", true, true)) }
        assertEquals(SpeechAction.SPEAK, restored.update(errorA, "F3", true, true))
        assertEquals(SpeechAction.NONE, restored.update(errorA, "F3", true, true))
    }

    @Test fun offOnRequiresNewEvidenceAndNeverReadsTheCurrentErrorOnToggle() {
        val p=CoachingSpeechPolicy()
        assertEquals(SpeechAction.SPEAK,p.update(errorA,"SQUAT/session/1/1",true,true))
        assertEquals(SpeechAction.STOP,p.update(errorA,"SQUAT/session/1/1",false,true))
        assertEquals(SpeechAction.NONE,p.update(errorB,"SQUAT/session/1/2",false,true))
        assertEquals(SpeechAction.NONE,p.update(errorB,"SQUAT/session/1/2",true,true))
        assertEquals(SpeechAction.SPEAK,p.update(errorB,"SQUAT/session/1/3",true,true))
    }
    @Test fun duplicateAndReverseFramesCannotChangeTheSpokenError() {
        val p=CoachingSpeechPolicy()
        assertEquals(SpeechAction.SPEAK,p.update(errorA,"SQUAT/session/1/100",true,true))
        assertEquals(SpeechAction.NONE,p.update(errorB,"SQUAT/session/1/99",true,true))
        assertEquals(SpeechAction.NONE,p.update(errorB,"SQUAT/session/1/100",true,true))
        assertEquals(SpeechAction.SPEAK,p.update(errorB,"SQUAT/session/1/101",true,true))
    }
    @Test fun previousSessionsAndSegmentsStayRetiredEvenWithLargerTimestamps() {
        val p=CoachingSpeechPolicy()
        p.update(errorA,"SQUAT/old/1/10",true,true)
        assertEquals(SpeechAction.STOP,p.update(errorB,"LUNGE/new/1/20",true,true))
        assertEquals(SpeechAction.NONE,p.update(errorB,"LUNGE/new/1/20",true,true))
        assertEquals(SpeechAction.SPEAK,p.update(errorB,"LUNGE/new/1/21",true,true))
        assertEquals(SpeechAction.NONE,p.update(errorA,"SQUAT/old/1/999",true,true))
        assertEquals(SpeechAction.STOP,p.update(errorA,"LUNGE/new/2/22",true,true))
        assertEquals(SpeechAction.SPEAK,p.update(errorA,"LUNGE/new/2/23",true,true))
        assertEquals(SpeechAction.NONE,p.update(errorB,"LUNGE/new/1/1000",true,true))
    }
    @Test fun speakingEngineCoalescesFastUpdatesToTheLatestCurrentFeedback() {
        val p=CoachingSpeechPolicy()
        p.update(errorA,"1",true,true)
        assertEquals(SpeechAction.NONE,p.update(errorB,"2",true,false))
        assertEquals(SpeechAction.NONE,p.update(errorA,"3",true,false))
        assertEquals(SpeechAction.NONE,p.update(errorA,"3",true,true))
        assertEquals(SpeechAction.SPEAK,p.update(errorB,"4",true,true))
    }
}
