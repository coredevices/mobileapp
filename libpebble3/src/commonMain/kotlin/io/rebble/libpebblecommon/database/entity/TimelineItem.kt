package io.rebble.libpebblecommon.database.entity

import androidx.room.Embedded
import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.MillisecondDuration
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemFlag
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemType
import io.rebble.libpebblecommon.structmapper.SUUID
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.PebbleColor
import io.rebble.libpebblecommon.util.TimelineAttributeFactory.createStringListAttribute
import io.rebble.libpebblecommon.util.TimelineAttributeFactory.createTextAttribute
import io.rebble.libpebblecommon.util.TimelineAttributeFactory.createUByteAttribute
import io.rebble.libpebblecommon.util.TimelineAttributeFactory.createUIntAttribute
import io.rebble.libpebblecommon.util.TimelineAttributeFactory.createUIntListAttribute
import io.rebble.libpebblecommon.util.toProtocolNumber
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlin.uuid.Uuid

@GenerateRoomEntity(
    primaryKey = "itemId",
    databaseId = BlobDatabase.Notification,
    onlyInsertAfter = true,
    windowAfterSecs = 1 * 60 * 60 * 24, // 1 day
    windowBeforeSecs = -1,
    sendDeletions = SendDeletions.ExplicitOnly,
    manualSync = false,
)
public data class TimelineNotification internal constructor(
    override val itemId: Uuid,
    @Embedded
    override val content: TimelineItemFields,

    ) : DbTimelineItem {
    override fun type(): TimelineItemType = TimelineItemType.Notification

    override fun skipForWatch(params: ValueParams): Boolean {
        val config = params.libPebbleConfigFlow.value
        return TimelineItemFlag.SILENT in content.flags &&
            config.notificationConfig.respectDoNotDisturb &&
            !watchReceivesWatchPrefs(params.capabilities, config)
    }
}

@GenerateRoomEntity(
    primaryKey = "itemId",
    databaseId = BlobDatabase.Pin,
    windowBeforeSecs = 5 * 60 * 60 * 24, // 3 days
    windowAfterSecs = 1 * 60 * 60 * 24, // 1 day
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
public data class TimelinePin internal constructor(
    override val itemId: Uuid,
    @Embedded
    override val content: TimelineItemFields,
    val backingId: String?,
) : DbTimelineItem {
    override fun type(): TimelineItemType = TimelineItemType.Pin
}

@GenerateRoomEntity(
    primaryKey = "itemId",
    databaseId = BlobDatabase.Reminder,
    windowBeforeSecs = 5 * 60 * 60 * 24, // 3 days
    windowAfterSecs = 1 * 60 * 60 * 24, // 1 day
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
public data class TimelineReminder internal constructor(
    override val itemId: Uuid,
    @Embedded
    override val content: TimelineItemFields,
) : DbTimelineItem {
    override fun type(): TimelineItemType = TimelineItemType.Reminder
}

@Serializable
public sealed class BaseAttribute {
    internal abstract val attribute: TimelineAttribute

    internal abstract fun asAttribute(): TimelineItem.Attribute

    @Serializable
    internal data class TextAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val text: String,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute = createTextAttribute(attribute, text)
    }

    @Serializable
    internal data class TextListAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val text: List<String>,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute =
            createStringListAttribute(attribute, text)
    }

    @Serializable
    internal data class IconAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val icon: TimelineIcon,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute = createUIntAttribute(attribute, icon.id or 0x80000000u)
    }

    @Serializable
    internal data class ColorAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val color: PebbleColor,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute =
            createUByteAttribute(attribute, color.toProtocolNumber())
    }

    @Serializable
    internal data class UIntListAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val list: List<UInt>,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute =
            createUIntListAttribute(attribute, list)
    }

    @Serializable
    internal data class UIntAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val value: UInt,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute =
            createUIntAttribute(attribute, value)
    }

    @Serializable
    internal data class UByteAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val value: UByte,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute =
            createUByteAttribute(attribute, value)
    }

    @Serializable
    internal data class UByteArrayAttribute internal constructor(
        override val attribute: TimelineAttribute,
        val value: UByteArray,
    ) : BaseAttribute() {
        override fun asAttribute(): TimelineItem.Attribute =
            TimelineItem.Attribute(attribute.id, value)
    }
}

@Serializable
public data class BaseAction internal constructor(
    val actionID: UByte,
    val type: TimelineActionType,
    val attributes: List<BaseAttribute>,
    val internalType: String? = null,
    val pluginAction: PluginActionRef? = null,
    /** Phone-only: passed to the handler registered for [internalType]. */
    val internalData: String? = null,
) {
    internal fun asAction(): TimelineItem.Action =
        TimelineItem.Action(actionID, type, attributes.map { it.asAttribute() })
}

/** Phone-only: an action of the item's parent plugin, run when this one is invoked. */
@Serializable
public data class PluginActionRef internal constructor(
    val action: String,
    val args: JsonObject = JsonObject(emptyMap()),
    /** The arg the user's reply goes in, for an action that asks for one. */
    val inputArg: String? = null,
)

public data class TimelineItemFields internal constructor(
    val parentId: Uuid,
    val timestamp: MillisecondInstant,
    val duration: MillisecondDuration,
    val flags: List<TimelineItemFlag>,
    val layout: TimelineItemLayout,
    val attributes: List<BaseAttribute>,
    val actions: List<BaseAction>,
)

// Sending an attribute a watch doesn't know is not harmless: firmware indexes a fixed-size array by
// attribute id when it verifies an item, so an unknown id writes out of bounds. Watches advertising
// SupportsUnknownTimelineAttributes skip unknown ids, so newer attributes are gated on it.
private val TimelineAttribute.requiredCapability: ProtocolCapsFlag?
    get() = when (this) {
        TimelineAttribute.VibrationPattern -> ProtocolCapsFlag.SupportsCustomVibePatterns
        TimelineAttribute.ImageAspectRatio -> ProtocolCapsFlag.SupportsNotificationImages
        TimelineAttribute.WeatherPinKind -> ProtocolCapsFlag.SupportsUnknownTimelineAttributes
        else -> null
    }

private val TimelineActionType.requiredCapability: ProtocolCapsFlag?
    get() = when (this) {
        TimelineActionType.OpenChat -> ProtocolCapsFlag.SupportsChatHistory
        else -> null
    }

internal interface DbTimelineItem : BlobDbItem {
    val itemId: Uuid
    val content: TimelineItemFields
    fun type(): TimelineItemType

    // LastUpdated is a display-only freshness stamp; excluding it avoids re-syncing an
    // otherwise-unchanged item (weather sets it to now on every fetch).
    override fun recordHashCode(): Int =
        content.copy(attributes = content.attributes.filterNot { it.attribute == TimelineAttribute.LastUpdated })
            .hashCode()
    override fun key(): UByteArray = SUUID(StructMapper(), itemId).toBytes()
    override fun value(params: ValueParams): UByteArray? {
        val item = TimelineItem(
            itemId = itemId,
            parentId = content.parentId,
            timestampSecs = content.timestamp.instant.epochSeconds.toUInt(),
            duration = content.duration.duration.inWholeMinutes.toUShort(),
            type = type(),
            flags = TimelineItemFlag.makeFlags(content.flags),
            layout = content.layout,
            attributes = content.attributes.filterNot { attr ->
                attr.attribute.requiredCapability?.let { it !in params.capabilities } == true
            }.map { it.asAttribute() },
            actions = content.actions.filterNot { action ->
                action.type.requiredCapability?.let { it !in params.capabilities } == true
            }.map { it.asAction() },
        )
        return item.toBytes()
    }
}
