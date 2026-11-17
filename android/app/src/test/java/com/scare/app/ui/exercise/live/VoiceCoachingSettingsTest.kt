package com.scare.app.ui.exercise.live

import com.scare.app.R
import com.scare.app.data.settings.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class VoiceCoachingSettingsTest {
    private class Storage(var value:Boolean=true, val readFails:Boolean=false, var writeFails:Boolean=false):VoiceSettingsStorage {
        val writes=mutableListOf<Boolean>()
        override fun readEnabled():Boolean {if(readFails)throw IOException();return value}
        override fun writeEnabled(enabled:Boolean):Boolean {writes.add(enabled);if(writeFails)return false;value=enabled;return true}
    }
    private suspend fun waitUntil(condition:()->Boolean)=withTimeout(5000){while(!condition())yield()}
    @Test fun firstInstallReadsOnAndSavedOffRestoresInANewOwner()=runBlocking{
        val disk=Storage();val first=VoiceCoachingSettings(disk,this)
        try{waitUntil{first.state.value.loaded};assertTrue(first.state.value.enabled);first.setEnabled(false);waitUntil{disk.writes.size==1}}
        finally{first.close()}
        val second=VoiceCoachingSettings(disk,this)
        try{waitUntil{second.state.value.loaded};assertFalse(second.state.value.enabled)}finally{second.close()}
    }
    @Test fun offAppliesBeforeStorageWorkAndOrderedRapidWritesKeepLastChoice()=runBlocking{
        val disk=Storage();val settings=VoiceCoachingSettings(disk,this)
        try{
            waitUntil{settings.state.value.loaded};settings.setEnabled(false)
            assertFalse(settings.state.value.enabled);assertTrue(disk.writes.isEmpty())
            val expected=listOf(false,true,false,true,false)
            expected.drop(1).forEach(settings::setEnabled)
            waitUntil{disk.writes.size==expected.size}
            assertEquals(expected,disk.writes);assertFalse(disk.value)
        }finally{settings.close()}
    }
    @Test fun readFailureFailsClosedAndExplicitChoiceDoesNotCrash()=runBlocking{
        val settings=VoiceCoachingSettings(Storage(readFails=true),this)
        try{waitUntil{settings.state.value.loaded};assertFalse(settings.state.value.enabled);assertTrue(settings.state.value.storageFailed)
            settings.setEnabled(true);waitUntil{!settings.state.value.storageFailed};assertTrue(settings.state.value.enabled)
        }finally{settings.close()}
    }
    @Test fun writeFailureKeepsCurrentOffAndReportsThatPersistenceIsNotConfirmed()=runBlocking{
        val disk=Storage(writeFails=true);val settings=VoiceCoachingSettings(disk,this)
        try{waitUntil{settings.state.value.loaded};settings.setEnabled(false);waitUntil{settings.state.value.storageFailed}
            assertFalse(settings.state.value.enabled);assertTrue(disk.value)
            disk.writeFails=false;settings.setEnabled(false);waitUntil{!settings.state.value.storageFailed};assertFalse(disk.value)
        }finally{settings.close()}
    }
    @Test fun thrownWriteFailureIsContainedAndFutureWritesStillWork()=runBlocking{
        var writes=0
        val storage=object:VoiceSettingsStorage{
            override fun readEnabled()=true
            override fun writeEnabled(enabled:Boolean):Boolean {if(++writes==1)throw SecurityException();return true}
        }
        val settings=VoiceCoachingSettings(storage,this)
        try{waitUntil{settings.state.value.loaded};settings.setEnabled(false);waitUntil{settings.state.value.storageFailed}
            settings.setEnabled(true);waitUntil{!settings.state.value.storageFailed};assertEquals(2,writes)
        }finally{settings.close()}
    }
    @Test fun settingsDoNotAcceptTogglesBeforeInitialRead()=runBlocking{
        val settings=VoiceCoachingSettings(Storage(),this)
        settings.setEnabled(false)
        try{waitUntil{settings.state.value.loaded};assertTrue(settings.state.value.enabled)}finally{settings.close()}
    }
    @Test fun headersSeparateUserChoiceEngineReadinessAndActualSpeech(){
        assertEquals(R.string.live_voice_off,voiceHeaderResource(false,true,SpeechEngineState.SPEAKING,false))
        assertEquals(R.string.live_voice_off,voiceHeaderResource(false,true,SpeechEngineState.UNAVAILABLE,false))
        assertEquals(R.string.live_voice_initializing,voiceHeaderResource(false,false,SpeechEngineState.READY,false))
        assertEquals(R.string.live_voice_initializing,voiceHeaderResource(true,true,SpeechEngineState.INITIALIZING,false))
        assertEquals(R.string.live_voice_initializing,voiceHeaderResource(true,true,SpeechEngineState.QUEUED,false))
        assertEquals(R.string.live_voice_ready,voiceHeaderResource(true,true,SpeechEngineState.READY,false))
        assertEquals(R.string.live_voice_speaking,voiceHeaderResource(true,true,SpeechEngineState.SPEAKING,false))
        assertEquals(R.string.live_v2_voice_unavailable,voiceHeaderResource(true,true,SpeechEngineState.UNAVAILABLE,false))
    }
}