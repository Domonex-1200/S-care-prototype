package com.scare.app.data.settings

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Device preference only: never stores an account, credentials, session or pose data. */
class AndroidVoiceSettingsStorage(context: Context, name: String = "voice_coaching") : VoiceSettingsStorage {
    private val preferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun readEnabled(): Boolean = preferences.getBoolean("enabled", true)
    // Called only by the settings IO worker; commit reports failures that apply cannot report.
    override fun writeEnabled(enabled: Boolean): Boolean = preferences.edit().putBoolean("enabled", enabled).commit()
}
object AndroidVoiceCoachingSettings {
    @Volatile private var instance: VoiceCoachingSettings? = null
    fun get(context: Context): VoiceCoachingSettings = instance ?: synchronized(this) {
        instance ?: VoiceCoachingSettings(AndroidVoiceSettingsStorage(context),
            CoroutineScope(SupervisorJob() + Dispatchers.IO)).also { instance = it }
    }
}
