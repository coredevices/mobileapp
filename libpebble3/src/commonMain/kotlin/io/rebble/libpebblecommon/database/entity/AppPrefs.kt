package io.rebble.libpebblecommon.database.entity

import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.database.entity.WeatherPrefsValue.Companion.asBytes
import io.rebble.libpebblecommon.database.entity.WeatherPrefsValue.Companion.encodeToString
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.structmapper.SFixedString
import io.rebble.libpebblecommon.structmapper.SUByte
import io.rebble.libpebblecommon.structmapper.SUUID
import io.rebble.libpebblecommon.structmapper.SUUIDList
import io.rebble.libpebblecommon.structmapper.StructMappable
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.Endian
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid

@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.AppConfigs,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
internal data class AppPrefsEntry(
    val id: String,
    val value: String,
) : BlobDbItem {
    override fun key(): UByteArray = SFixedString(
        mapper = StructMapper(),
        initialSize = id.length,
        default = id,
    ).toBytes()

    override fun value(params: ValueParams): UByteArray? {
        return when (id) {
            KEY_WEATHER_APP -> WeatherPrefsValue.fromString(value)?.asBytes()
            KEY_SEND_TEXT_APP -> sendTextPrefsBytes(json.decodeFromString<List<Uuid>>(value))
            else -> null
        }
    }

    override fun recordHashCode(): Int = hashCode()
}

private const val KEY_WEATHER_APP = "weatherApp"
private const val KEY_SEND_TEXT_APP = "sendTextApp"
private val json = Json { ignoreUnknownKeys = true }

internal suspend fun AppPrefsEntryDao.setWeatherSettings(weatherPrefs: WeatherPrefsValue) {
    insertOrReplace(
        AppPrefsEntry(
            id = KEY_WEATHER_APP,
            value = weatherPrefs.encodeToString(),
        )
    )
}

internal suspend fun AppPrefsEntryDao.setChatContacts(contactIds: List<Uuid>) {
    insertOrReplace(AppPrefsEntry(id = KEY_SEND_TEXT_APP, value = json.encodeToString(contactIds)))
}

/** Each contact's address shares its id (see [ChatContact]). */
internal fun sendTextPrefsBytes(contactIds: List<Uuid>): UByteArray =
    ubyteArrayOf(contactIds.size.toUByte()) + contactIds.flatMap { id ->
        val uuid = SUUID(StructMapper(), id).toBytes()
        uuid + uuid + ubyteArrayOf(1u)
    }

@Serializable
internal data class WeatherPrefsValue(
    val locationUuids: List<Uuid>,
) {
    companion object {
        fun WeatherPrefsValue.encodeToString(): String = json.encodeToString(this)
        fun fromString(value: String?): WeatherPrefsValue? = value?.let { json.decodeFromString(value) }
        fun WeatherPrefsValue.asBytes(): UByteArray = WeatherPrefsBlobItem(locationUuids).toBytes()
    }
}

internal class WeatherPrefsBlobItem(
    locationUuids: List<Uuid>,
) : StructMappable(endianness = Endian.Little) {
    val numLocations: SUByte = SUByte(m, locationUuids.size.toUByte())
    val uuids: SUUIDList = SUUIDList(m, locationUuids)
}