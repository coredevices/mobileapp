package io.rebble.libpebblecommon.connection.endpointmanager.timeline

import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.os.Bundle
import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.connection.DisplayedNotificationReplyResult
import io.rebble.libpebblecommon.connection.NotificationApps
import io.rebble.libpebblecommon.connection.NotificationReplies
import io.rebble.libpebblecommon.database.entity.BaseAction
import io.rebble.libpebblecommon.database.entity.MuteState
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.AndroidPebbleNotificationListenerConnection
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotification
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction
import io.rebble.libpebblecommon.io.rebble.libpebblecommon.notification.LibPebbleNotificationAction.SemanticAction
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem
import io.rebble.libpebblecommon.services.blobdb.TimelineActionResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AndroidNotificationActionHandler(
    private val notificationListenerConnection: AndroidPebbleNotificationListenerConnection,
    private val notificationApps: NotificationApps,
    private val strings: LibPebbleStringsFlow,
) : PlatformNotificationActionHandler, NotificationReplies {
    companion object {
        private val logger = Logger.withTag(PlatformNotificationActionHandler::class.simpleName!!)
    }

    private fun errorResponse(): TimelineActionResult {
        return TimelineActionResult(
            success = false,
            icon = TimelineIcon.ResultFailed,
            title = strings.value.resultFailed
        )
    }

    private val platformActions = mutableMapOf<Uuid, Map<UByte, LibPebbleNotificationAction>>()
    private val displayedItems = MutableStateFlow<List<DisplayedItem>>(emptyList())

    override fun onDisplayedItem(itemId: Uuid?) {
        displayedItems.update {
            (it + DisplayedItem(Clock.System.now(), itemId)).takeLast(MAX_DISPLAYED_ITEMS)
        }
    }

    override suspend fun replyToDisplayedNotification(
        text: String,
        at: Instant
    ): DisplayedNotificationReplyResult {
        val notification = displayedNotificationAt(at)
            ?: return DisplayedNotificationReplyResult.NoNotificationDisplayed
        val replyAction = notification.replyAction()
        val replyInput = replyAction?.remoteInput?.remoteInput
            ?: return DisplayedNotificationReplyResult.NotReplyable
        val fillIntent = Intent()
        RemoteInput.addResultsToIntent(
            arrayOf(replyInput),
            fillIntent,
            Bundle().apply { putString(replyInput.resultKey, text.take(1024 - 1)) }
        )
        replyAction.pendingIntent?.let { actionIntent(it, fillIntent) }
            ?: return DisplayedNotificationReplyResult.Failed
        return DisplayedNotificationReplyResult.Sent(title = notification.title)
    }

    override fun canReplyToDisplayedNotification(at: Instant): Boolean =
        displayedNotificationAt(at)?.replyAction()?.remoteInput?.remoteInput != null

    private fun displayedNotificationAt(at: Instant) =
        displayedItemAt(displayedItems.value, at)?.let { notificationListenerConnection.getNotification(it) }

    private fun LibPebbleNotification.replyAction() =
        actions.firstOrNull { it.type == LibPebbleNotificationAction.ActionType.Reply }

    //TODO: Set from e.g. notification service
    fun setActionHandlers(itemId: Uuid, actionHandlers: Map<UByte, LibPebbleNotificationAction>) {
        platformActions[itemId] = actionHandlers
    }

    private fun makeFillIntent(
        pebbleInvokeAttrs: List<TimelineItem.Attribute>,
        notificationAction: LibPebbleNotificationAction
    ): Intent? {
        val responseText = pebbleInvokeAttrs.firstOrNull {
            it.attributeId.get() == TimelineAttribute.Title.id
        }?.content?.get()?.asByteArray()?.decodeToString()
            ?.take(1024 - 1) ?: run {
            logger.e { "No response text found for action while handling: $notificationAction" }
            return null
        }
        val replyInput = notificationAction.remoteInput?.remoteInput ?: run {
            logger.e { "No reply input found for action while handling: $notificationAction" }
            return null
        }
        val fillIntent = Intent()
        RemoteInput.addResultsToIntent(
            arrayOf(replyInput),
            fillIntent,
            Bundle().apply {
                putString(replyInput.resultKey, responseText)
            }
        )
        return fillIntent
    }

    private suspend fun handleReply(
        pebbleInvokeAttrs: List<TimelineItem.Attribute>,
        notificationAction: LibPebbleNotificationAction
    ): TimelineActionResult {
        val fillIntent =
            makeFillIntent(pebbleInvokeAttrs, notificationAction) ?: return errorResponse()
        val resultCode =
            notificationAction.pendingIntent?.let { actionIntent(it, fillIntent) } ?: run {
                logger.e { "No pending intent found while handling: $notificationAction as Reply" }
                return errorResponse()
            }
        logger.d { "handleReply() actionIntent result code: $resultCode" }
        return TimelineActionResult(
            success = true,
            icon = TimelineIcon.ResultSent,
            title = strings.value.resultReplied
        )
    }

    private suspend fun handleGeneric(notificationAction: LibPebbleNotificationAction): TimelineActionResult {
        val resultCode = notificationAction.pendingIntent?.let { actionIntent(it) } ?: run {
            logger.e { "No pending intent found while handling: $notificationAction as Generic" }
            return errorResponse()
        }
        logger.d { "handleGeneric() actionIntent result code: $resultCode" }
        return notificationAction.genericActionResult(strings.value)
    }

    private suspend fun handleDismiss(itemId: Uuid): TimelineActionResult {
        notificationListenerConnection.dismissNotification(itemId)
        return TimelineActionResult(
            success = true,
            icon = TimelineIcon.ResultDismissed,
            title = strings.value.resultDismissed
        )
    }

    private fun handleMuteApp(action: LibPebbleNotificationAction): TimelineActionResult {
        notificationApps.updateNotificationAppMuteState(
            packageName = action.packageName,
            muteState = MuteState.Always,
        )
        return TimelineActionResult(
            success = true,
            icon = TimelineIcon.ResultMute,
            title = strings.value.resultMuted
        )
    }

    private fun handleMuteChannel(action: LibPebbleNotificationAction): TimelineActionResult {
        val channelId = action.channelId ?: return errorResponse()
        notificationApps.updateNotificationChannelMuteState(
            packageName = action.packageName,
            channelId = channelId,
            muteState = MuteState.Always,
        )
        return TimelineActionResult(
            success = true,
            icon = TimelineIcon.ResultMute,
            title = strings.value.resultMuted
        )
    }

    override suspend operator fun invoke(
        itemId: Uuid,
        action: BaseAction,
        attributes: List<TimelineItem.Attribute>
    ): TimelineActionResult {
        val actionId = action.actionID
        val notificationAction =
            notificationListenerConnection.getNotificationAction(itemId, actionId)
                ?: run {
                    logger.e { "No notification found for action ID $actionId while handling: $itemId" }
                    return errorResponse()
                }
        logger.d { "Handling notification action on itemId $itemId: ${notificationAction.type}" }
        return when (notificationAction.type) {
            LibPebbleNotificationAction.ActionType.Reply -> handleReply(
                attributes,
                notificationAction
            )

            LibPebbleNotificationAction.ActionType.Dismiss -> handleDismiss(itemId)
            LibPebbleNotificationAction.ActionType.MuteApp -> handleMuteApp(notificationAction)
            LibPebbleNotificationAction.ActionType.MuteChannel -> handleMuteChannel(
                notificationAction
            )

            else -> handleGeneric(notificationAction)
        }
    }

    private suspend fun actionIntent(intent: PendingIntent, fillIntent: Intent? = null): Int? {
        val actionContext =
            notificationListenerConnection.getService()
        if (actionContext == null) {
            logger.w { "No service context to perform action" }
            return null
        }
        return suspendCancellableCoroutine { continuation ->
            val callback =
                PendingIntent.OnFinished { pendingIntent, intent, resultCode, resultData, resultExtras ->
                    continuation.resume(resultCode)
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val activityOptions = ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                }
                intent.send(
                    actionContext,
                    0,
                    fillIntent,
                    callback,
                    null,
                    null,
                    activityOptions.toBundle()
                )
            } else {
                intent.send(actionContext, 0, fillIntent, callback, null)
            }
        }
    }
}

internal fun LibPebbleNotificationAction.genericActionResult(strings: LibPebbleStrings): TimelineActionResult {
    fun result(icon: TimelineIcon, title: String) = TimelineActionResult(
        success = true,
        icon = icon,
        title = title,
    )

    resultTitle?.let { return result(TimelineIcon.GenericConfirmation, it) }
    return when (semanticAction) {
        SemanticAction.MarkAsRead -> result(TimelineIcon.NotificationGoogleInbox, strings.resultMarkedRead)
        SemanticAction.MarkAsUnread -> result(TimelineIcon.GenericEmail, strings.resultMarkedUnread)
        SemanticAction.Delete -> result(TimelineIcon.ResultDeleted, strings.resultDeleted)
        SemanticAction.Archive -> result(TimelineIcon.GenericConfirmation, strings.resultArchived)
        SemanticAction.Mute -> result(TimelineIcon.ResultMute, strings.resultMuted)
        SemanticAction.Unmute -> result(TimelineIcon.ResultUnmute, strings.resultUnmuted)
        SemanticAction.ThumbsUp -> result(TimelineIcon.ThumbsUp, strings.resultLiked)
        // The firmware has no thumbs-down result icon.
        SemanticAction.ThumbsDown -> result(TimelineIcon.GenericConfirmation, strings.resultDisliked)
        SemanticAction.Call -> result(TimelineIcon.DuringPhoneCall, strings.resultCalling)
        // A reply reaching this path had no remote input, so nothing was sent.
        SemanticAction.Reply -> result(TimelineIcon.GenericConfirmation, strings.resultComplete)
        SemanticAction.None -> result(TimelineIcon.GenericConfirmation, strings.resultComplete)
    }
}

private const val MAX_DISPLAYED_ITEMS = 32

internal data class DisplayedItem(val since: Instant, val itemId: Uuid?)

internal fun displayedItemAt(history: List<DisplayedItem>, at: Instant): Uuid? =
    history.lastOrNull { it.since <= at }?.itemId
