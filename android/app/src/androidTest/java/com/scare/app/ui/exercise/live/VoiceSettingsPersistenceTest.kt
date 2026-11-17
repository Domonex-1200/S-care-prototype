package com.scare.app.ui.exercise.live

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.data.settings.AndroidVoiceSettingsStorage
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class VoiceSettingsPersistenceTest {
    @Test fun privateDeviceChoiceDefaultsOnAndRestoresAcrossStorageOwners() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "voice_test_${UUID.randomUUID()}"
        try {
            val first = AndroidVoiceSettingsStorage(context, name)
            assertTrue(first.readEnabled()); assertTrue(first.writeEnabled(false))
            assertFalse(AndroidVoiceSettingsStorage(context, name).readEnabled())
            assertTrue(AndroidVoiceSettingsStorage(context, name).writeEnabled(true))
            assertTrue(AndroidVoiceSettingsStorage(context, name).readEnabled())
        } finally { context.deleteSharedPreferences(name) }
    }
}
