package io.rebble.libpebblecommon.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import co.touchlab.kermit.Logger
import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.packets.blobdb.AppMetadata
import io.rebble.libpebblecommon.packets.blobdb.WatchPermission
import io.rebble.libpebblecommon.structmapper.SUUID
import io.rebble.libpebblecommon.structmapper.StructMapper
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

private val logger = Logger.withTag("LockerEntry")

@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.App,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = true,
)
internal data class LockerEntry(
    val id: Uuid,
    val version: String,
    val title: String,
    val type: String,
    val developerName: String,
    val configurable: Boolean,
    val pbwVersionCode: String,
    val category: String? = null,
    val sideloaded: Boolean = false,
    val sideloadeTimestamp: MillisecondInstant? = null,
    @Embedded
    val appstoreData: LockerEntryAppstoreData? = null,
    val platforms: List<LockerEntryPlatform>,
    val iosCompanion: CompanionApp? = null,
    val androidCompanion: CompanionApp? = null,

    @ColumnInfo(defaultValue = "0")
    val orderIndex: Int = 0,
    @ColumnInfo(defaultValue = "0")
    val systemApp: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val active: Boolean = false,
    @ColumnInfo(defaultValue = "NULL")
    val capabilities: List<String>? = null,
    @ColumnInfo(defaultValue = "NULL")
    val grantedPermissions: List<String>? = null,
    /** [WatchPermission] bits. */
    @ColumnInfo(defaultValue = "0")
    val watchPermissions: Int = 0,
    /** Serialized [io.rebble.libpebblecommon.plugin.PluginManifest] when this pbw carries a plugin. Phone-only; not synced to the watch. */
    @ColumnInfo(defaultValue = "NULL")
    val pluginManifest: String? = null,
    /** The pbw's appinfo `configPage` (an http(s) URL, or a filename in the pbw). Phone-only. */
    @ColumnInfo(defaultValue = "NULL")
    val configPage: String? = null,
    /** Below 2 is a legacy app. */
    @ColumnInfo(defaultValue = "1")
    val manifestVersion: Int = 1,
    @ColumnInfo(defaultValue = "0")
    val hiddenInLauncher: Boolean = false,
) : BlobDbItem {
    override fun key(): UByteArray = SUUID(StructMapper(), id).toBytes()

    override fun value(params: ValueParams): UByteArray? {
        return asMetadata(
            params.platform,
            watchPermissions = if (ProtocolCapsFlag.SupportsAppPermissions in params.capabilities) {
                watchPermissions.toUInt()
            } else null,
        )?.toBytes()
    }

    // Only some fields should trigger a watch resync if changed:
    override fun recordHashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + version.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + type.hashCode()
        result = 31 * result + developerName.hashCode()
        result = 31 * result + pbwVersionCode.hashCode()
        result = 31 * result + sideloaded.hashCode()
        result = 31 * result + (sideloadeTimestamp?.hashCode() ?: 0)
        result = 31 * result + platforms.recordHashCode()
        result = 31 * result + watchPermissions
        result = 31 * result + hiddenInLauncher.hashCode()
        return result
    }
}

private const val PROCESS_INFO_VISIBILITY_HIDDEN = 0x2u

internal fun LockerEntry.asMetadata(platform: WatchType, watchPermissions: UInt? = null): AppMetadata? {
    // Pick the best-matching variant for this watch.
    val entryPlatform = platform.getCompatibleAppVariants().firstNotNullOfOrNull { variant ->
        platforms.firstOrNull { it.name == variant.codename }
    } ?: run {
        logger.d { "No compatible platform found for $id" }
        return null
    }
    val appVersionMatch = APP_VERSION_REGEX.find(version)
    val appVersionMajor = appVersionMatch?.groupValues?.getOrNull(1) ?: "0"
    val appVersionMinor = appVersionMatch?.groupValues?.getOrNull(2) ?: "0"
    val sdkVersionMatch = APP_VERSION_REGEX.find(entryPlatform.sdkVersion)
    val sdkVersionMajor = sdkVersionMatch?.groupValues?.getOrNull(1) ?: run {
        logger.d { "No sdk version major found for $id ($title)" }
        return null
    }
    val sdkVersionMinor = sdkVersionMatch.groupValues.getOrNull(2) ?: run {
        logger.d { "No sdk version minor found for $id ($title)" }
        return null
    }
    return AppMetadata(
        uuid = id,
        flags = entryPlatform.processInfoFlags.toUInt()
            .let { if (hiddenInLauncher) it or PROCESS_INFO_VISIBILITY_HIDDEN else it },
        icon = entryPlatform.pbwIconResourceId.toUInt(),
        // Wire protocol uses one byte per version component, so clamp any
        // value > 255 instead of throwing — apps with three-digit version
        // segments would otherwise abort BlobDB sync to the watch.
        appVersionMajor = appVersionMajor.toVersionByte(),
        appVersionMinor = appVersionMinor.toVersionByte(),
        sdkVersionMajor = sdkVersionMajor.toVersionByte(),
        sdkVersionMinor = sdkVersionMinor.toVersionByte(),
        appName = title,
        watchPermissions = watchPermissions,
    )
}

private fun String.toVersionByte(): UByte =
    toUIntOrNull()?.coerceAtMost(UByte.MAX_VALUE.toUInt())?.toUByte() ?: 0u

internal data class LockerEntryAppstoreData internal constructor(
    val hearts: Int,
    val developerId: String,
    val timelineEnabled: Boolean,
    val removeLink: String,
    val shareLink: String,
    val pbwLink: String,
    val userToken: String?,
    val sourceLink: String? = null,
    val storeId: String? = null,
)

@Serializable
public data class CompanionApp(
    val id: Int,
    val icon: String,
    val name: String,
    val url: String? = null,
    val required: Boolean,
    @SerialName("pebblekit_version") val pebblekitVersion: String
)

@Serializable
internal data class LockerEntryPlatform(
    val lockerEntryId: Uuid,
    val sdkVersion: String,
    val processInfoFlags: Int,
    val name: String,
    val screenshotImageUrl: String? = null,
    val listImageUrl: String? = null,
    val iconImageUrl: String? = null,
    val pbwIconResourceId: Int,
    val description: String? = null,
    val listImageTintable: Boolean = false,
)

// Only some fields should trigger a watch resync if changed:
internal fun LockerEntryPlatform.recordHashCode(): Int {
    var result = sdkVersion.hashCode()
    result = 31 * result + processInfoFlags.hashCode()
    result = 31 * result + pbwIconResourceId
    return result
}

internal fun List<LockerEntryPlatform>.recordHashCode(): Int {
    var result = 0
    for (platform in this) {
        result = 31 * result + platform.recordHashCode()
    }
    return result
}

public val APP_VERSION_REGEX: Regex = Regex("(\\d+)\\.(\\d+)(:?-.*)?")
