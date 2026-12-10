package io.rebble.libpebblecommon.chat

import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationInterruptionLevel
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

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
) : ChatPlatform {
    private val logger = Logger.withTag("IosChatPlatform")
    private val queue = ShortcutTaskQueue(::postTrigger, ::removeTrigger)
    private var recheck: Job? = null
    private val _availability = MutableStateFlow(
        when {
            !chatSupported() -> ChatAvailability.Unsupported
            settings.getBoolean(KEY_SHORTCUT_WORKS, false) -> ChatAvailability.Ready
            else -> ChatAvailability.NeedsShortcut
        }
    )
    override val availability: StateFlow<ChatAvailability> = _availability.asStateFlow()

    private suspend fun run(op: String, number: String = "", text: String = ""): ShortcutResult? =
        if (chatSupported()) queue.run(op, number, text) else null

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
        if (chatSupported()) {
            _availability.value = if (ok) ChatAvailability.Ready else ChatAvailability.NeedsShortcut
        }
        return ok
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

    // A read, so the Messages access prompt comes up during setup.
    override suspend fun testShortcut(): Boolean {
        val read = run(ChatShortcutTask.OP_READ)
        logger.i { "Shortcut read: success=${read?.success} conversations=${read?.conversations?.size} messages=${read?.messages?.size}" }
        return record(read?.takeIf { it.success }?.let(::isCurrent))
    }

    override suspend fun send(number: String, text: String): Boolean {
        val result = run(ChatShortcutTask.OP_SEND, number, text)
        if (result == null) recheckShortcut()
        return result?.success == true
    }

    override suspend fun readMessages(): ShortcutResult? {
        val result = run(ChatShortcutTask.OP_READ)
        if (result == null) recheckShortcut()
        return result?.takeIf { it.success }
    }

    override fun takeShortcutTask(): ChatShortcutTask? = queue.take()

    override fun reportShortcutResult(taskId: String, result: ShortcutResult) = queue.report(taskId, result)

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

    companion object {
        /** Must match the category AppDelegate presents in the foreground. */
        const val TRIGGER_CATEGORY = "pebble_chat_trigger"
        private const val TRIGGER_ID_PREFIX = "pebble_chat_trigger_"
        private const val BROKEN_ID = "pebble_chat_broken"
        private const val CHAT_SETTINGS_DEEP_LINK = "pebble://navbar/chat"
        private const val KEY_SHORTCUT_WORKS = "chat_shortcut_works"
        private val PING_PICKUP_WAIT = 4.seconds
        private val RECHECK_PICKUP_WAIT = 15.seconds
        private val RECHECK_DELAY = 5.seconds

        /** Must be at most `SHORTCUT_VERSION` in make_pebble_chat.py; raise both when the app needs a newer shortcut. */
        private const val MIN_SHORTCUT_VERSION = 1
    }
}
