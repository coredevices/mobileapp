package io.rebble.libpebblecommon.database

import com.russhwolf.settings.ExperimentalSettingsApi
import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.serialization.decodeValue
import com.russhwolf.settings.serialization.encodeValue
import io.rebble.libpebblecommon.chat.CHAT_FAVOURITES_SEEDED_KEY
import io.rebble.libpebblecommon.chat.IMESSAGE_RECHECKED_KEY
import io.rebble.libpebblecommon.connection.SEEDED_BONDED_KEY
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.DevicesWhichHaveSyncedSettings
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.PREF_KEY_DEVICES_HAVE_SYNCED_SETTINGS
import kotlinx.serialization.ExperimentalSerializationApi
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalSettingsApi::class, ExperimentalSerializationApi::class)
class ForgetDatabaseStateTest {
    @Test
    fun onlyWhatDescribesTheDatabaseIsForgotten() {
        val none = DevicesWhichHaveSyncedSettings(emptySet())
        val settings = MapSettings(SEEDED_BONDED_KEY to true, CHAT_FAVOURITES_SEEDED_KEY to true, IMESSAGE_RECHECKED_KEY to 1L, "other" to true)
        settings.encodeValue(PREF_KEY_DEVICES_HAVE_SYNCED_SETTINGS, DevicesWhichHaveSyncedSettings(setOf("watch")))
        settings.forgetDatabaseState()
        assertEquals(none, settings.decodeValue(PREF_KEY_DEVICES_HAVE_SYNCED_SETTINGS, none))
        assertEquals(setOf("other"), settings.keys)
    }
}
