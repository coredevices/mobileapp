package io.rebble.libpebblecommon.database.entity

import androidx.room.ColumnInfo
import co.touchlab.kermit.Logger
import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem.Attribute
import io.rebble.libpebblecommon.services.blobdb.DbWrite
import io.rebble.libpebblecommon.structmapper.SFixedList
import io.rebble.libpebblecommon.structmapper.SFixedString
import io.rebble.libpebblecommon.structmapper.SUByte
import io.rebble.libpebblecommon.structmapper.SUInt
import io.rebble.libpebblecommon.structmapper.StructMappable
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.DataBuffer
import io.rebble.libpebblecommon.util.Endian
import io.rebble.libpebblecommon.util.TimelineAttributeFactory
import kotlinx.serialization.Serializable
import io.rebble.libpebblecommon.timeline.toPebbleColor
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.time.Instant

@GenerateRoomEntity(
    primaryKey = "packageName",
    databaseId = BlobDatabase.CannedResponses,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
public data class NotificationAppItem internal constructor(
    val packageName: String,
    val name: String,
    val muteState: MuteState,
    val channelGroups: List<ChannelGroup>,
    /**
     * Last time [muteState] was changed. Used to resolve conflicts with watch on iOS.
     */
    val stateUpdated: MillisecondInstant,
    val lastNotified: MillisecondInstant,
    /**
     * Timestamp when the mute should expire (for temporary mutes like "mute for 1 hour" or "mute for 1 day").
     * If null, the mute is permanent or based on schedule (Weekdays/Weekends).
     */
    @ColumnInfo(defaultValue = "null")
    val muteExpiration: MillisecondInstant? = null,
    @ColumnInfo(defaultValue = "null")
    val vibePatternName: String?,
    @ColumnInfo(defaultValue = "null")
    val colorName: String?,
    @ColumnInfo(defaultValue = "null")
    val iconCode: String?,
    @ColumnInfo(defaultValue = "0")
    val allowDuplicates: Boolean = false,
    /** Send the photo attached to this app's notifications, when there is one. */
    @ColumnInfo(defaultValue = "1")
    val sendImages: Boolean = true,
    @ColumnInfo(defaultValue = "0")
    val isSystemApp: Boolean = false,
    /**
     * Set true for rows inserted by NotificationHandler in response to a notification from a
     * package not visible to PackageManager (typically a cross-profile or secondary-user app).
     * Used by the sync deletion sweep to avoid clobbering these rows on the next OS sync.
     */
    @ColumnInfo(defaultValue = "0")
    val autoAdded: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val rulesUpdated: MillisecondInstant = Instant.fromEpochSeconds(0).asMillisecond(),
) : BlobDbItem {
    override fun key(): UByteArray =
        SFixedString(StructMapper(), packageName.length, packageName).toBytes()

    override fun value(params: ValueParams): UByteArray? {
        val attributesList = attributes {
            appName { name }
            muteDayOfWeek { muteState.value }
            lastUpdated { stateUpdated.instant }
            muteExpiration { muteExpiration?.instant ?: Instant.fromEpochSeconds(0) }
            
            vibePatternName?.let { name ->
                val pattern = params.vibePatternDao?.let { dao ->
                    runBlocking {
                        dao.getVibePattern(name)
                    }
                }
                pattern?.let {
                    vibrationPattern { it.pattern }
                }
            }
            
            colorName?.let { name ->
                io.rebble.libpebblecommon.timeline.TimelineColor.findByName(name)?.let { color ->
                    backgroundColor { color.toPebbleColor() }
                }
            }
            
            iconCode?.let { code ->
                io.rebble.libpebblecommon.packets.blobdb.TimelineIcon.fromCode(code)?.let { icon ->
                    icon { icon }
                }
            }
            
            val rules = params.notificationRuleDao?.let { dao ->
                runBlocking {
                    dao.getRulesForAppOnce(packageName = packageName)
                }
            }
            if (!rules.isNullOrEmpty()) {
                val bytesList = mutableListOf<UByte>()
                bytesList.add(rules.size.toUByte())
                for (rule in rules) {
                    val type = if (rule.matchType == io.rebble.libpebblecommon.database.entity.MatchType.Regex) 1u.toUByte() else 0u.toUByte()
                    val field = when (rule.matchField) {
                        io.rebble.libpebblecommon.database.entity.MatchField.Title -> 1u.toUByte()
                        io.rebble.libpebblecommon.database.entity.MatchField.Body -> 2u.toUByte()
                        else -> 0u.toUByte()
                    }
                    val case = if (rule.caseSensitive) 1u.toUByte() else 0u.toUByte()
                    bytesList.add(type)
                    bytesList.add(field)
                    bytesList.add(case)
                    val strBytes = rule.pattern.encodeToByteArray()
                    for (b in strBytes) {
                        bytesList.add(b.toUByte())
                    }
                    bytesList.add(0u.toUByte())
                }
                notificationFilteringRules { bytesList.toUByteArray() }
            }
        }.map { it.asAttribute() }
        
        // While Chat can send, Messages notifications on iOS get a Reply action, and one to open the chat on the watch.
        val replies = if (packageName == ChatRepliesEntry.MESSAGES_APP_ID) {
            params.chatRepliesDao?.let { runBlocking { it.getEntry(ChatRepliesEntry.KEY) } }
        } else null
        val reply = replies?.replyAction(
            ChatRepliesEntry.MESSAGES_REPLY_ACTION_ID,
            TimelineActionType.AncsResponse,
            title = params.strings?.value?.actionReply,
        )
        val openChat = params.strings?.value?.actionOpenChat?.takeIf {
            replies != null && ProtocolCapsFlag.SupportsChatHistory in params.capabilities &&
                params.libPebbleConfigFlow.value.watchConfig.syncChatHistory
        }?.let { title ->
            TimelineItem.Action(
                ActionsListBuilder.OPEN_CHAT_ACTION_ID,
                TimelineActionType.OpenChat,
                listOf(TimelineAttributeFactory.createTextAttribute(TimelineAttribute.Title, title)),
            )
        }
        val entity = NotificationAppBlobItem(attributes = attributesList, actions = listOfNotNull(reply, openChat))
        return entity.toBytes()
    }

    override fun recordHashCode(): Int = hashCode()
}

public fun NotificationAppItem.everNotified(): Boolean =
    lastNotified.instant.epochSeconds > Instant.DISTANT_PAST.epochSeconds

@Serializable
public enum class MuteState(public val value: UByte) {
    Always(127u),
    Weekends(65u),
    Weekdays(62u),
    Never(0u),
    Exempt(1u), // Not support on watch (only use for android things)
    ;

    public companion object {
        public fun fromValue(value: UByte): MuteState = entries.firstOrNull { it.value == value } ?: Never
    }
}

@Serializable
public data class ChannelGroup(
    val id: String,
    val name: String?,
    val channels: List<ChannelItem>,
)

@Serializable
public data class ChannelItem internal constructor(
    val id: String,
    val name: String,
    val muteState: MuteState,
    val vibrationPattern: List<UInt>? = null,
)

internal class NotificationAppBlobItem(
    flags: UInt = 0u,
    attributes: List<Attribute> = emptyList(),
    actions: List<TimelineItem.Action> = emptyList()
) : StructMappable() {
    val flags: SUInt = SUInt(m, flags, endianness = Endian.Little)
    val attrCount: SUByte = SUByte(m, attributes.size.toUByte())
    val actionCount: SUByte = SUByte(m, actions.size.toUByte())
    val attributes: SFixedList<TimelineItem.Attribute> = SFixedList(m, attrCount.get().toInt(), attributes) {
        Attribute(0u, ubyteArrayOf())
    }.apply {
        linkWithCount(attrCount)
    }
    val actions: SFixedList<TimelineItem.Action> = SFixedList(m, actionCount.get().toInt(), actions) {
        TimelineItem.Action(
            0u,
            TimelineActionType.Empty,
            emptyList()
        )
    }.apply {
        linkWithCount(actionCount)
    }
}

private val logger = Logger.withTag("NotificationAppItem")

internal fun DbWrite.asNotificationAppItem(): NotificationAppItem? {
    try {
        val packageName = key.asByteArray().decodeToString()
        val item = NotificationAppBlobItem().apply { fromBytes(DataBuffer(value)) }
        val appName =
            item.attributes.get(TimelineAttribute.AppName)?.asByteArray()?.decodeToString()
        if (appName == null) {
            logger.e("appName is null")
            return null
        }
        val mutedState = item.attributes.get(TimelineAttribute.MuteDayOfWeek)?.let {
            MuteState.fromValue(it[0])
        }
        if (mutedState == null) {
            logger.e("mutedState is null")
            return null
        }
        val lastUpdated = timestamp.let { Instant.fromEpochSeconds(it.toLong()) }
        val muteExpiration = item.attributes.get(TimelineAttribute.MuteExpiration)?.let { expirationBytes ->
            if (expirationBytes.size >= 4) {
                val expirationSeconds = SUInt(StructMapper(), endianness = Endian.Little).apply {
                    fromBytes(DataBuffer(expirationBytes))
                }.get().toLong()
                if (expirationSeconds == 0L) null else Instant.fromEpochSeconds(expirationSeconds).asMillisecond()
            } else {
                null
            }
        }
//        val lastUpdated = item.attributes.get(TimelineAttribute.LastUpdated)
//            ?.getUIntAt(0, littleEndian = true)?.let { Instant.fromEpochSeconds(it.toLong()) }
//        if (lastUpdated == null) {
//            logger.e("lastUpdated is null")
//            return null
//        }
        return NotificationAppItem(
            packageName = packageName,
            muteState = mutedState,
            stateUpdated = lastUpdated.asMillisecond(),
            name = appName,
            channelGroups = emptyList(),
            lastNotified = lastUpdated.asMillisecond(),
            muteExpiration = muteExpiration,
            vibePatternName = null,
            colorName = null,
            iconCode = null,
            allowDuplicates = false,
            isSystemApp = false,
            autoAdded = false,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.d("decoding app record ${e.message}", e)
        return null
    }

}

private fun SFixedList<Attribute>.get(attribute: TimelineAttribute): UByteArray? =
    list.find { it.attributeId.get() == attribute.id }?.content?.get()

private val PHONE_OWNED_ATTRIBUTES = listOf(
    TimelineAttribute.VibrationPattern,
    TimelineAttribute.BackgroundColor,
    TimelineAttribute.Icon,
    TimelineAttribute.NotificationFilteringRules,
)

/** Whether the watch's copy of an app's prefs has everything only the phone sets: actions, vibration, colour, icon and rules. */
internal fun watchHasPhoneOwnedParts(phoneValue: UByteArray, watchValue: UByteArray): Boolean {
    val phone = NotificationAppBlobItem().apply { fromBytes(DataBuffer(phoneValue)) }
    val watch = NotificationAppBlobItem().apply { fromBytes(DataBuffer(watchValue)) }
    fun NotificationAppBlobItem.attribute(attribute: TimelineAttribute) = attributes.get(attribute)?.toList()
        // The watch keeps an empty rules list where the phone sends none.
        ?.takeUnless { attribute == TimelineAttribute.NotificationFilteringRules && it == listOf<UByte>(0u) }
    fun NotificationAppBlobItem.actionBytes() = actions.map { it.toBytes().toList() }
    return PHONE_OWNED_ATTRIBUTES.all { phone.attribute(it) == watch.attribute(it) } &&
        phone.actionBytes() == watch.actionBytes()
}
