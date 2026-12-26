package coredevices.ring.ui.screens.settings

import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.settings_speech_language
import coreapp.ring.generated.resources.settings_speech_language_cloud
import coreapp.ring.generated.resources.settings_speech_language_detected
import coreapp.ring.generated.resources.settings_speech_language_not_selectable
import coredevices.util.models.CactusSTTMode
import coredevices.util.models.ModelDownloadStatus
import coredevices.util.models.ModelInfo
import coredevices.util.transcription.SpeechModelAvailability
import coredevices.util.transcription.spokenLanguageLabel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechSectionTest {

    @Test
    fun onlyTheEnginesThatReachTheCloudNeedAnAccount() {
        assertFalse(CactusSTTMode.LocalOnly.needsSignIn())
        assertFalse(CactusSTTMode.PlatformOnly.needsSignIn())
        assertTrue(CactusSTTMode.RemoteOnly.needsSignIn())
        assertTrue(CactusSTTMode.RemoteFirst.needsSignIn())
        assertTrue(CactusSTTMode.LocalFirst.needsSignIn())
    }

    @Test
    fun localLanguageIsLockedEvenWhileModelDetailsLoad() {
        val multi = ModelInfo(slug = "parakeet-tdt-0.6b-v3", supportsMultiLanguage = true)
        val single = ModelInfo(slug = "parakeet-tdt-0.6b-v2", supportsMultiLanguage = false)
        assertNull(spokenLanguageRowSubtitle(CactusSTTMode.LocalOnly, "es"))

        assertEquals(Res.string.settings_speech_language_detected, localLanguageSubtitle(multi))
        assertEquals(Res.string.settings_speech_language_not_selectable, localLanguageSubtitle(single))
        assertEquals(Res.string.settings_speech_language_not_selectable, localLanguageSubtitle(null))
    }

    @Test
    fun mixedModesOfferLanguageSelectionOnlyForTheCloud() {
        for (mode in listOf(CactusSTTMode.LocalFirst, CactusSTTMode.RemoteFirst)) {
            assertEquals(Res.string.settings_speech_language_cloud, languageSettingTitle(mode))
            assertEquals(spokenLanguageLabel("es"), spokenLanguageRowSubtitle(mode, "es"))
        }
    }

    @Test
    fun cloudAndPlatformShowTheSavedLanguageOrAutomatic() {
        for (mode in listOf(CactusSTTMode.RemoteOnly, CactusSTTMode.PlatformOnly)) {
            assertEquals(Res.string.settings_speech_language, languageSettingTitle(mode))
            assertEquals(spokenLanguageLabel("es"), spokenLanguageRowSubtitle(mode, "es"))
            assertEquals("Automatic", spokenLanguageRowSubtitle(mode, null))
        }
    }

    @Test
    fun thePlatformEngineNeedsItsOwnModelDownloadNotACactusOne() {
        assertTrue(speechEngineNeedsDownload(CactusSTTMode.PlatformOnly, onDeviceSupported = false, hasOfflineModels = false, platformModelNeedsDownload = true))
        assertFalse(speechEngineNeedsDownload(CactusSTTMode.PlatformOnly, onDeviceSupported = true, hasOfflineModels = false, platformModelNeedsDownload = false))
        assertTrue(speechEngineNeedsDownload(CactusSTTMode.LocalOnly, onDeviceSupported = true, hasOfflineModels = false, platformModelNeedsDownload = false))
        assertFalse(speechEngineNeedsDownload(CactusSTTMode.RemoteOnly, onDeviceSupported = true, hasOfflineModels = false, platformModelNeedsDownload = true))
    }

    @Test
    fun platformModelRowDescribesTheLanguageAndItsState() {
        val idle = ModelDownloadStatus.Idle
        assertEquals("Dutch · Not downloaded", platformModelSubtitle("nl", SpeechModelAvailability.NotDownloaded, idle))
        assertEquals("Dutch · Downloaded", platformModelSubtitle("nl", SpeechModelAvailability.Installed, idle))
        assertEquals("Automatic · Downloading 42%", platformModelSubtitle(null, SpeechModelAvailability.NotDownloaded, ModelDownloadStatus.Downloading("platform-native", 0.42f)))
    }

    @Test
    fun onlyTheLocalEnginesNeedAModelChoice() {
        assertTrue(CactusSTTMode.LocalOnly.needsLocalModel())
        assertTrue(CactusSTTMode.LocalFirst.needsLocalModel())
        assertTrue(CactusSTTMode.RemoteFirst.needsLocalModel())
        assertFalse(CactusSTTMode.RemoteOnly.needsLocalModel())
        assertFalse(CactusSTTMode.PlatformOnly.needsLocalModel())
    }
}
