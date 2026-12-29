package io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification

import android.app.Notification.WearableExtender
import android.service.notification.StatusBarNotification
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.chat.ChatLink
import io.rebble.libpebblecommon.NotificationConfig
import io.rebble.libpebblecommon.SystemAppIDs.ANDROID_NOTIFICATIONS_UUID
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.entity.ChannelItem
import io.rebble.libpebblecommon.database.entity.ContactEntity
import io.rebble.libpebblecommon.database.entity.NotificationAppItem
import io.rebble.libpebblecommon.database.entity.NotificationEntity
import io.rebble.libpebblecommon.database.entity.TimelineNotification
import io.rebble.libpebblecommon.database.entity.buildTimelineNotification
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction.ActionType
import io.rebble.libpebblecommon.notification.NotificationDecision
import io.rebble.libpebblecommon.notification.NotificationImage
import io.rebble.libpebblecommon.notification.fitGroupTitle
import io.rebble.libpebblecommon.notification.processor.NotificationProperties
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout
import io.rebble.libpebblecommon.util.toPebbleColor
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal data class LibPebbleNotification(
    val packageName: String,
    val uuid: Uuid,
    val groupKey: String?,
    val key: String,
    val timestamp: Instant,
    val title: String?,
    val body: String?,
    val sender: String? = null,
    val icon: TimelineIcon,
    val actions: List<LibPebbleNotificationAction>,
    val people: List<ContactEntity>,
    val vibrationPattern: List<UInt>?,
    val color: Int? = null, // ARGB
    /** Previous timeline notification UUIDs for which we should also handle actions */
    val previousUuids: List<Uuid>,
    /** Height/width in sixteenths of the attached image, if there is one. */
    val imageAspect: UByte? = null,
    /** Where to read the attached image from; dropped once it has been cached. */
    val image: NotificationImage? = null,
    /**
     * Identifies the message this notification is about; outlives [image] so it can take part in
     * deduplication.
     */
    val messageKey: String? = null,
    val silent: Boolean = false,
    val chatLink: ChatLink? = null,
) {
    fun displayDataEquals(other: LibPebbleNotification): Boolean {
        return packageName == other.packageName &&
                title == other.title &&
                body == other.body &&
                // Consecutive photos share the sender's name and the app's "Image" placeholder
                // body, so without the message identity every attachment after the first looks like
                // a duplicate. The aspect stands in for "has an image", which is what makes the
                // re-post that finally carries the photo count as new.
                messageKey == other.messageKey &&
                imageAspect == other.imageAspect
    }

    /** True if this is [previous] re-posted once its image became available. */
    fun addsImageTo(previous: LibPebbleNotification): Boolean =
        imageAspect != null && previous.imageAspect == null &&
                displayDataEquals(previous.copy(imageAspect = imageAspect))

    companion object {
        fun actionsFromStatusBarNotification(
            sbn: StatusBarNotification,
            app: NotificationAppItem,
            channel: ChannelItem?,
            notificationConfig: NotificationConfig,
            notificationProperties: NotificationProperties?,
            strings: LibPebbleStrings,
        ): List<LibPebbleNotificationAction> {
            val dismissAction = LibPebbleNotificationAction.dismissActionFromNotification(
                packageName = sbn.packageName,
                notification = sbn.notification,
                strings = strings,
            )
            val contentAction = LibPebbleNotificationAction.contentActionFromNotification(
                packageName = sbn.packageName,
                notification = sbn.notification,
                strings = strings,
            )
            val muteAction = LibPebbleNotificationAction.muteActionFrom(app, strings)
            val muteChannelAction = LibPebbleNotificationAction.muteChannelActionFrom(
                app = app,
                channel = channel,
                strings = strings,
            )
            val wearableActions = WearableExtender(sbn.notification).actions
            val actionsToUse = when {
                wearableActions != null && wearableActions.isNotEmpty() -> wearableActions
                else -> sbn.notification.actions?.asList() ?: emptyList()
            }
            val actions = actionsToUse.mapNotNull {
                LibPebbleNotificationAction.fromNotificationAction(
                    packageName = sbn.packageName,
                    action = it,
                    notificationConfig = notificationConfig,
                    notificationProperties = notificationProperties,
                )
            }
            val replyActions = actions.filter { it.type == ActionType.Reply }
            val nonReplyActions = actions.filterNot { it.type == ActionType.Reply }
            return buildList {
                dismissAction?.let { add(it) }
                addAll(replyActions)
                addAll(nonReplyActions)
                contentAction?.let { add(it) }
                muteAction?.let { add(it) }
                muteChannelAction?.let { add(it) }
            }
        }
    }

    fun toTimelineNotification(
        config: NotificationConfig,
        strings: LibPebbleStrings,
    ): TimelineNotification = buildTimelineNotification(
        timestamp = timestamp,
        parentId = ANDROID_NOTIFICATIONS_UUID,
    ) {
        itemID = uuid
        val (watchTitle, watchSender) = fitGroupTitle(title, sender)

        layout = TimelineItemLayout.GenericNotification
        if (silent) {
            flags { silent() }
        }
        attributes {
            watchTitle?.let {
                title { it }
            }
            body?.let {
                body { it }
            }
            watchSender?.let {
                sender { it }
            }
            color?.let {
                backgroundColor { it.toPebbleColor() }
            }
            vibrationPattern?.let {
                vibrationPattern { it }
            }
            imageAspect?.let {
                uByte(TimelineAttribute.ImageAspectRatio) { it }
            }
            tinyIcon { icon }
        }
        actions {
            // After the replies, before the rest.
            val openChatIndex = actions.indexOfLast { it.type == ActionType.Dismiss || it.type == ActionType.Reply } + 1
            actions.forEachIndexed { index, action ->
                if (index == openChatIndex) chatLink?.let { openChat(it.chatId, strings.actionOpenChat) }
                action(action.type.toProtocolType()) {
                    attributes {
                        title { action.title }
                        if (action.type == ActionType.Reply) {
                            val combined =
                                config.cannedResponses +
                                        action.remoteInput?.suggestedResponses.orEmpty()
                            cannedResponse { combined }
                        }
                    }
                }
            }
            if (openChatIndex == actions.size) chatLink?.let { openChat(it.chatId, strings.actionOpenChat) }
        }
    }.let { notification ->
        // Android indexes the original actions by ID. Change display order only after IDs are assigned.
        val content = notification.content
        if (config.dismissActionLast && content.actions.firstOrNull()?.type == TimelineActionType.Dismiss) {
            notification.copy(content = content.copy(actions = content.actions.drop(1) + content.actions.first()))
        } else {
            notification
        }
    }
}

internal fun LibPebbleNotification.toEntity(
    decision: NotificationDecision,
    channelId: String?,
): NotificationEntity = NotificationEntity(
    pkg = packageName,
    key = key,
    groupKey = groupKey,
    timestamp = timestamp.asMillisecond(),
    title = title,
    body = body,
    decision = decision,
    channelId = channelId,
    people = people.map { it.lookupKey },
)

internal fun NotificationResult.notification(): LibPebbleNotification? = when (this) {
    is NotificationResult.Extracted -> notification
    NotificationResult.NotProcessed -> null
}

