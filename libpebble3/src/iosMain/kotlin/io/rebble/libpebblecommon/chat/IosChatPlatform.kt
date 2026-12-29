package io.rebble.libpebblecommon.chat

import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import io.rebble.libpebblecommon.LibPebbleAnalytics
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIApplication
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationInterruptionLevel
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource

@OptIn(ExperimentalForeignApi::class)
internal actual fun chatSupported(): Boolean =
    NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(cValue<NSOperatingSystemVersion> {
        majorVersion = 27
        minorVersion = 0
        patchVersion = 0
    })

/**
 * Sends through the "Pebble Chat" shortcut: the app posts a silent notification, the shortcut's
 * automation (triggered by notifications from this app) fetches the task through an App Intent, runs
 * it and reports back.
 */
internal class IosChatPlatform(
    private val settings: Settings,
    private val strings: LibPebbleStringsFlow,
    private val scope: LibPebbleCoroutineScope,
    private val analytics: LibPebbleAnalytics,
) : ChatPlatform {
    private val logger = Logger.withTag("IosChatPlatform")
    private val queue = ShortcutTaskQueue(::postTrigger, ::removeTrigger, ::abandonTrigger, analytics)
    private var recheck: Job? = null
    private val _availability = MutableStateFlow(currentAvailability())
    override val availability: StateFlow<ChatAvailability> = _availability.asStateFlow()

    private suspend fun run(
        op: String,
        number: String = "",
        text: String = "",
        bodyFilter: String = "",
        messageLimit: Int? = null,
        messagesBefore: Instant? = null,
        withRecipients: Boolean = false,
    ): ShortcutResult? =
        if (chatSupported()) queue.run(op, number, text, bodyFilter, messageLimit, messagesBefore, withRecipients) else null

    /** Null if the shortcut didn't answer. */
    private suspend fun ping(pickupWait: Duration): Boolean? {
        if (!chatSupported()) return false
        val ping = queue.run(ChatShortcutTask.OP_PING, pickupWait = pickupWait)
        if (ping?.success != true) return null
        return isCurrent(ping)
    }

    private fun isCurrent(result: ShortcutResult): Boolean {
        if (result.shortcutVersion < MIN_SHORTCUT_VERSION) logger.w { "Shortcut version ${result.shortcutVersion} is too old" }
        return result.shortcutVersion >= MIN_SHORTCUT_VERSION
    }

    private fun record(works: Boolean?): Boolean {
        val ok = works == true
        settings.putBoolean(KEY_SHORTCUT_WORKS, ok)
        _availability.value = currentAvailability()
        return ok
    }

    private fun currentAvailability(): ChatAvailability {
        val works = settings.getBoolean(KEY_SHORTCUT_WORKS, false)
        // No stored version but a working shortcut means v1, from before versions were stored.
        val version = settings.getIntOrNull(KEY_SHORTCUT_VERSION) ?: if (works) 1 else null
        return when {
            !chatSupported() -> ChatAvailability.Unsupported
            version != null && version < MIN_SHORTCUT_VERSION -> ChatAvailability.NeedsShortcutUpdate
            works -> ChatAvailability.Ready
            else -> ChatAvailability.NeedsShortcut
        }
    }

    /** After a task the shortcut didn't answer: turns Chat off only if two later pings also fail. */
    private fun recheckShortcut() {
        if (recheck?.isActive == true) return
        recheck = scope.launch {
            delay(RECHECK_DELAY)
            val works = ping(PING_PICKUP_WAIT) ?: run {
                delay(RECHECK_DELAY)
                ping(RECHECK_PICKUP_WAIT)
            }
            if (works == true) return@launch
            logger.w { "Shortcut stopped working (answered=${works != null})" }
            val wasReady = _availability.value == ChatAvailability.Ready
            record(works)
            if (wasReady) notifyShortcutBroken()
        }
    }

    // A read, so the Messages access prompt comes up during setup. Only one message, so a phone with many
    // conversations can still pass.
    override suspend fun testShortcut(): Boolean {
        val started = TimeSource.Monotonic.markNow()
        val read = run(ChatShortcutTask.OP_READ, text = READ_MESSAGES_ONLY, messageLimit = 1)
        val duration = started.elapsedNow()
        logger.i { "Shortcut read: success=${read?.success} conversations=${read?.conversations?.size} messages=${read?.messages?.size}" }
        val works = read?.takeIf { it.success }?.let(::isCurrent)
        val result = when {
            read == null -> "not_picked_up"
            !read.success -> "failed"
            works == false -> "outdated"
            else -> "success"
        }
        analytics.logEvent("chat_setup_test", mapOf("result" to result, "duration_ms" to duration.inWholeMilliseconds.toString()))
        return record(works)
    }

    override suspend fun send(number: String, text: String): Boolean {
        val result = run(ChatShortcutTask.OP_SEND, number, text)
        if (result == null) recheckShortcut()
        return result?.success == true
    }

    override suspend fun readMessages(bodyFilter: String, before: Instant?, limit: Int?): ShortcutResult? {
        val result = run(
            ChatShortcutTask.OP_READ, text = READ_MESSAGES_ONLY, bodyFilter = bodyFilter, messageLimit = limit,
            messagesBefore = before, withRecipients = true,
        )
        if (result == null) recheckShortcut()
        return result?.takeIf { it.success }
    }

    // Runs without the user asking, so a failure doesn't turn Chat off.
    override suspend fun readNewestMessages(limit: Int, before: Instant?): ShortcutResult? =
        run(ChatShortcutTask.OP_READ, text = READ_MESSAGES_ONLY, messageLimit = limit, messagesBefore = before)?.takeIf { it.success }

    override fun takeShortcutTask(): ChatShortcutTask? = queue.take()

    override fun reportShortcutResult(taskId: String, result: ShortcutResult) {
        settings.putInt(KEY_SHORTCUT_VERSION, result.shortcutVersion)
        // An old copy is still installed (e.g. kept alongside the new one): Chat stays off until a test passes.
        if (result.shortcutVersion < MIN_SHORTCUT_VERSION) record(false)
        queue.report(taskId, result)
    }

    private fun postTrigger(taskId: String) {
        val content = UNMutableNotificationContent()
        content.setBody(strings.value.chatShortcutTrigger)
        content.setCategoryIdentifier(TRIGGER_CATEGORY)
        content.setInterruptionLevel(UNNotificationInterruptionLevel.UNNotificationInterruptionLevelPassive)
        val request = UNNotificationRequest.requestWithIdentifier(TRIGGER_ID_PREFIX + taskId, content, null)
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(request) { error ->
            if (error != null) logger.w { "Couldn't post shortcut trigger: $error" }
        }
    }

    private fun notifyShortcutBroken() {
        val content = UNMutableNotificationContent()
        content.setTitle(strings.value.chatShortcutBrokenTitle)
        content.setBody(strings.value.chatShortcutBrokenBody)
        content.setUserInfo(mapOf<Any?, Any?>("notification-deepLink" to CHAT_SETTINGS_DEEP_LINK))
        val request = UNNotificationRequest.requestWithIdentifier(BROKEN_ID, content, null)
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(request) { error ->
            if (error != null) logger.w { "Couldn't post shortcut broken notification: $error" }
        }
    }

    private fun removeTrigger(taskId: String) {
        UNUserNotificationCenter.currentNotificationCenter().removeDeliveredNotificationsWithIdentifiers(listOf(TRIGGER_ID_PREFIX + taskId))
    }

    private fun abandonTrigger(taskId: String) {
        val id = TRIGGER_ID_PREFIX + taskId
        val center = UNUserNotificationCenter.currentNotificationCenter()
        scope.launch(Dispatchers.Main) {
            val app = UIApplication.sharedApplication
            val appState = app.applicationState
            val unlocked = app.protectedDataAvailable
            center.getNotificationSettingsWithCompletionHandler { settings ->
                center.getDeliveredNotificationsWithCompletionHandler { notifications ->
                    @Suppress("UNCHECKED_CAST")
                    val delivered = (notifications as List<UNNotification>?)?.any { it.request.identifier == id }
                    logger.w {
                        "Trigger not picked up: delivered=$delivered appState=$appState unlocked=$unlocked " +
                            "auth=${settings?.authorizationStatus} alert=${settings?.alertSetting} " +
                            "notificationCenter=${settings?.notificationCenterSetting} " +
                            "scheduledDelivery=${settings?.scheduledDeliverySetting}"
                    }
                    center.removeDeliveredNotificationsWithIdentifiers(listOf(id))
                }
            }
        }
    }

    companion object {
        /** Must match the category AppDelegate presents in the foreground. */
        const val TRIGGER_CATEGORY = "pebble_chat_trigger"
        private const val TRIGGER_ID_PREFIX = "pebble_chat_trigger_"
        private const val BROKEN_ID = "pebble_chat_broken"
        private const val CHAT_SETTINGS_DEEP_LINK = "pebble://navbar/chat"
        private const val KEY_SHORTCUT_WORKS = "chat_shortcut_works"

        /** The version the shortcut last reported; unset if it never reported, or reported before versions were stored. */
        private const val KEY_SHORTCUT_VERSION = "chat_shortcut_version"

        /** A read task's text when it needs no conversations; must match make_pebble_chat.py. */
        private const val READ_MESSAGES_ONLY = "messages"
        private val PING_PICKUP_WAIT = 4.seconds
        private val RECHECK_PICKUP_WAIT = 15.seconds
        private val RECHECK_DELAY = 5.seconds

        /** Must be at most `SHORTCUT_VERSION` in make_pebble_chat.py; raise both when the app needs a newer shortcut. */
        private const val MIN_SHORTCUT_VERSION = 4
    }
}
