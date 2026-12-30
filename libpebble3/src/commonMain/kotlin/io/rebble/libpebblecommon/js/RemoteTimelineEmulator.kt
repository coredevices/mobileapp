package io.rebble.libpebblecommon.js

import co.touchlab.kermit.Logger
import com.eygraber.uri.Uri
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.database.dao.TimelineNotificationRealDao
import io.rebble.libpebblecommon.database.dao.TimelinePinRealDao
import io.rebble.libpebblecommon.database.dao.TimelineReminderRealDao
import io.rebble.libpebblecommon.database.entity.ActionsListBuilder
import io.rebble.libpebblecommon.database.entity.AttributesListBuilder
import io.rebble.libpebblecommon.database.entity.PluginActionRef
import io.rebble.libpebblecommon.database.entity.TimelineNotification
import io.rebble.libpebblecommon.database.entity.TimelinePin
import io.rebble.libpebblecommon.database.entity.TimelineReminder
import io.rebble.libpebblecommon.database.entity.buildTimelineNotification
import io.rebble.libpebblecommon.database.entity.buildTimelinePin
import io.rebble.libpebblecommon.database.entity.buildTimelineReminder
import io.rebble.libpebblecommon.js.InterceptResponse.Companion.ERROR
import io.rebble.libpebblecommon.js.InterceptResponse.Companion.FORBIDDEN
import io.rebble.libpebblecommon.js.InterceptResponse.Companion.OK
import io.rebble.libpebblecommon.locker.AppFileReader
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout.Companion.fromCode
import io.rebble.libpebblecommon.permissions.AppPermissions
import io.rebble.libpebblecommon.permissions.PermissionDecision
import io.rebble.libpebblecommon.plugin.PluginPermissions
import io.rebble.libpebblecommon.timeline.TimelineColor
import io.rebble.libpebblecommon.timeline.toPebbleColor
import io.rebble.libpebblecommon.util.PebbleColor
import io.rebble.libpebblecommon.util.toPebbleColor
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonObject
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val logger = Logger.withTag("RemoteTimelineEmulator")

public class RemoteTimelineEmulator internal constructor(
    private val watchConfigFlow: WatchConfigFlow,
    private val json: Json,
    private val timelinePinRealDao: TimelinePinRealDao,
    private val timelineReminderRealDao: TimelineReminderRealDao,
    private val timelineNotificationRealDao: TimelineNotificationRealDao,
    private val permissions: AppPermissions,
    private val strings: LibPebbleStringsFlow,
    private val appFileReader: AppFileReader,
) : HttpInterceptor {
    override val servedLocally: Boolean = true

    override fun shouldIntercept(url: String): Boolean {
        if (!watchConfigFlow.value.emulateRemoteTimeline) {
            return false
        }
        val uri = Uri.parseOrNull(url)
        if (uri?.authority == null) {
            return false
        }
//        logger.v { "shouldIntercept: uri=$uri path=${uri.path}" }
        return TIMELINE_API_AUTHORITIES.any { it.equals(uri.authority, ignoreCase = true) }
                && uri.path?.lowercase()?.startsWith("/v1/user/pins") == true
    }

    override suspend fun onIntercepted(url: String, method: String, body: String?, appUuid: Uuid): InterceptResponse {
        if (!watchConfigFlow.value.emulateRemoteTimeline) {
            logger.w { "Shouldn't have received onIntercepted if we aren't configured to intercept?" }
            return ERROR
        }
        val uri = Uri.parseOrNull(url)
        if (uri?.authority == null || body == null) {
            return ERROR
        }
//        logger.v { "onIntercepted: uri=$uri method=$method body=$body" }
        if (method == "PUT" || method == "POST") {
            logger.v { "onIntercepted: PUT/POST; inserting pin" }
            if (!mayAddPins(appUuid)) return FORBIDDEN
            insertPin(body, appUuid)
        } else if (method == "DELETE") {
            val pinIdentifer = uri.path?.substringAfter("/user/pins/")
            if (pinIdentifer == null) {
                logger.w { "Unknown DELETE path: ${uri.path}" }
            } else {
                logger.v { "onIntercepted: DELETE; deleting pin" }
                deletePin(appUuid = appUuid, pinIdentifier = pinIdentifer)
            }
        }
        return OK
    }

    internal suspend fun insertPin(pinJson: String, appUuid: Uuid) {
//        logger.v { "insertPin: pinJson=$pinJson" }
        val pin = try {
            json.decodeFromString(TimelinePinJson.serializer(), pinJson)
        } catch (e: SerializationException) {
            logger.w(e) { "Failed to parse pin JSON" }
            return
        } catch (e: IllegalArgumentException) {
            logger.w(e) { "Failed to parse pin JSON" }
            return
        }
//        logger.v { "insertPin: pin=$pin" }
        insertPin(appUuid, pin)
    }

    /** Callers check the app may add pins (`mayAddPins`). */
    internal suspend fun insertPin(appUuid: Uuid, pin: TimelinePinJson) {
        val existingPin = timelinePinRealDao.getPinsForWatchapp(appUuid).find { it.backingId == pin.id }
        val pinUuid = existingPin?.itemId ?: Uuid.random()
        val appIcons = appIcons(appUuid, listOf(pin.layout) + pin.reminders.orEmpty().map { it.layout })
        val timelinePin = asPin(jsonPin = pin, appUuid = appUuid, pinUuid = pinUuid, strings = strings.value, appIcons = appIcons)
        //        logger.v { "insertPin: timelinePin=$timelinePin" }
        if (timelinePin == null) {
            logger.w { "insert pin == null" }
            return
        }
        logger.v { "inserting pin ${timelinePin.itemId} (${pin.id})" }
        timelinePinRealDao.insertOrReplace(timelinePin)
        pin.notificationFor(existingPin, timelinePin)
            ?.takeIf { mayShowNotifications(appUuid) }
            ?.let { asNotification(it, appUuid) }
            ?.let { timelineNotificationRealDao.insertOrReplace(it) }
        timelineReminderRealDao.markForDeletionByParentId(timelinePin.itemId)
        pin.reminders?.forEach { reminder ->
            val timelineReminder = asReminder(jsonReminder = reminder, pinUuid = pinUuid, strings = strings.value, appIcons = appIcons)
            timelineReminder?.let { timelineReminderRealDao.insertOrReplace(it) }
        }
    }

    internal suspend fun showNotification(appUuid: Uuid, notificationJson: String) {
        val notification = try {
            json.decodeFromString(TimelineNotificationJson.serializer(), notificationJson)
        } catch (e: SerializationException) {
            logger.w(e) { "Failed to parse notification JSON" }
            return
        } catch (e: IllegalArgumentException) {
            logger.w(e) { "Failed to parse notification JSON" }
            return
        }
        if (!mayShowNotifications(appUuid)) return
        asNotification(notification, appUuid)?.let { timelineNotificationRealDao.insertOrReplace(it) }
    }

    /** The app's `app://images/<name>` icons, by their publishedMedia id. */
    private suspend fun appIcons(appUuid: Uuid, layouts: List<TimelineLayoutJson>): Map<String, UInt> {
        val usesAppIcons = layouts.any { layout ->
            listOfNotNull(layout.tinyIcon, layout.smallIcon, layout.largeIcon).any { it.startsWith("app://") }
        }
        if (!usesAppIcons) return emptyMap()
        return appFileReader.getAppFile(appUuid, "appinfo.json")?.let(::appIconsFrom).orEmpty()
    }

    internal suspend fun showSimpleNotification(appUuid: Uuid, title: String, body: String) {
        if (!mayShowNotifications(appUuid)) return
        timelineNotificationRealDao.insertOrReplace(
            buildTimelineNotification(parentId = appUuid, timestamp = Clock.System.now()) {
                layout = TimelineItemLayout.GenericNotification
                attributes {
                    title { title }
                    body { body }
                }
            }
        )
    }

    private suspend fun mayShowNotifications(appUuid: Uuid): Boolean =
        permissions.request(appUuid, PluginPermissions.SHOW_NOTIFICATIONS) == PermissionDecision.Granted

    internal suspend fun mayAddPins(appUuid: Uuid): Boolean =
        permissions.request(appUuid, PluginPermissions.TIMELINE) == PermissionDecision.Granted

    internal suspend fun deletePin(appUuid: Uuid, pinIdentifier: String): Boolean {
        logger.v { "deletePin: pinIdentifier=$pinIdentifier" }
        val existingPin = timelinePinRealDao.getPinsForWatchapp(appUuid).find { it.backingId == pinIdentifier }
        if (existingPin == null) {
            logger.i { "deletePin: Unknown pin identifier: $pinIdentifier" }
            return false
        }
        timelinePinRealDao.markForDeletionWithReminders(existingPin.itemId, timelineReminderRealDao)
        return true
    }

    public companion object {
        private val TIMELINE_API_AUTHORITIES = setOf(
            "timeline-api.rebble.io",
            "timeline-api.getpebble.com",
        )
    }
}

internal fun asReminder(
    jsonReminder: TimelineReminderJson,
    pinUuid: Uuid,
    strings: LibPebbleStrings,
    appIcons: Map<String, UInt> = emptyMap(),
): TimelineReminder? {
    val timelineLayout = fromCode(jsonReminder.layout.type)
    if (timelineLayout == null) {
        logger.w { "Unknown layout type: ${jsonReminder.layout.type}" }
        return null
    }
    return buildTimelineReminder(
        parentId = pinUuid,
        timestamp = jsonReminder.time,
    ) {
        layout = timelineLayout
        attributes {
            applyAttributesFrom(jsonReminder.layout, appIcons)
        }
        actions {
            action(TimelineActionType.Dismiss) {
                attributes { title { strings.actionDismiss } }
            }
            action(TimelineActionType.OpenPin) {
                attributes { title { strings.actionMore } }
            }
        }
    }
}

internal fun asPin(
    jsonPin: TimelinePinJson,
    appUuid: Uuid,
    pinUuid: Uuid,
    strings: LibPebbleStrings,
    appIcons: Map<String, UInt> = emptyMap(),
): TimelinePin? {
    val timelineLayout = fromCode(jsonPin.layout.type)
    if (timelineLayout == null) {
        logger.w { "Unknown layout type: ${jsonPin.layout.type}" }
        return null
    }
    return buildTimelinePin(
        parentId = appUuid,
        timestamp = jsonPin.time,
    ) {
        if (jsonPin.durationMinutes != null) {
            duration = jsonPin.durationMinutes.minutes
        }
        itemID = pinUuid
        backingId = jsonPin.id
        layout = timelineLayout
        attributes {
            applyAttributesFrom(jsonPin.layout, appIcons)
        }
        actions {
            applyActionsFrom(jsonPin.actions)
            action(TimelineActionType.Remove) {
                attributes { title { strings.actionRemove } }
            }
        }
    }
}

/** Apps re-PUT unchanged pins when they poll, so only a real change is an update. */
internal fun TimelinePinJson.notificationFor(existing: TimelinePin?, updated: TimelinePin): TimelineNotificationJson? =
    if (existing == null) createNotification else updateNotification?.takeIf { existing.content != updated.content }

internal fun asNotification(jsonNotification: TimelineNotificationJson, appUuid: Uuid): TimelineNotification? {
    val timelineLayout = fromCode(jsonNotification.layout.type)
        ?.takeIf { it == TimelineItemLayout.GenericNotification || it == TimelineItemLayout.CommNotification }
    if (timelineLayout == null) {
        logger.w { "Not a notification layout: ${jsonNotification.layout.type}" }
        return null
    }
    return buildTimelineNotification(
        parentId = appUuid,
        timestamp = jsonNotification.time ?: Clock.System.now(),
    ) {
        layout = timelineLayout
        attributes {
            // The watch looks up app icons through the notification's pin, and these have none.
            applyAttributesFrom(jsonNotification.layout, appIcons = emptyMap())
        }
        actions {
            applyActionsFrom(jsonNotification.actions)
        }
    }
}

private fun ActionsListBuilder.applyActionsFrom(jsonActions: List<TimelineActionJson>?) {
    jsonActions?.forEach { a ->
        when (a.type) {
            // Handled entirely on the watch: launches the item's parent app with
            // the launch code in launch_get_args().
            "openWatchApp" -> action(TimelineActionType.OpenWatchapp) {
                attributes {
                    title { a.title }
                    a.launchCode?.let { code -> launchCode { code } }
                }
            }
            "pluginAction" -> if (a.action == null) {
                logger.w { "pluginAction without an action: ${a.title}" }
            } else {
                val type = if (a.inputArg == null) TimelineActionType.Generic else TimelineActionType.Response
                action(type) {
                    attributes {
                        title { a.title }
                        a.replies?.let { cannedResponse { it } }
                    }
                    pluginAction = PluginActionRef(a.action, a.args ?: JsonObject(emptyMap()), a.inputArg)
                }
            }
            // Anything invoked on the phone without a handler shows "Failed" on
            // the watch (TimelineActionManager), so don't offer it.
            else -> logger.w { "Dropping unsupported action type: ${a.type}" }
        }
    }
}

private fun AttributesListBuilder.applyAttributesFrom(timelineLayoutJson: TimelineLayoutJson, appIcons: Map<String, UInt>) {
    timelineLayoutJson.title?.let { title { it } }
    timelineLayoutJson.subtitle?.let { subtitle { it } }
    timelineLayoutJson.body?.let { body { it } }
    timelineLayoutJson.shortTitle?.let { string(TimelineAttribute.ShortTitle) { it } }
    timelineLayoutJson.shortSubtitle?.let { string(TimelineAttribute.ShortSubtitle) { it } }
    timelineLayoutJson.locationName?.let { location { it } }
    timelineLayoutJson.sender?.let { sender { it } }
    timelineLayoutJson.subtitleTemplateString?.let {
        string(TimelineAttribute.SubtitleTemplateString) { it }
    }
    timelineLayoutJson.tinyIcon?.let { icon(TimelineAttribute.TinyIcon, it, appIcons) }
    timelineLayoutJson.smallIcon?.let { icon(TimelineAttribute.SmallIcon, it, appIcons) }
    timelineLayoutJson.largeIcon?.let { icon(TimelineAttribute.LargeIcon, it, appIcons) }
    timelineLayoutJson.primaryColor?.asPebbleColor()?.let { primaryColor { it } }
    timelineLayoutJson.secondaryColor?.asPebbleColor()?.let { secondaryColor { it } }
    timelineLayoutJson.backgroundColor?.asPebbleColor()?.let { backgroundColor { it } }
    timelineLayoutJson.headings?.let { stringList(TimelineAttribute.Headings) { it } }
    timelineLayoutJson.paragraphs?.let { stringList(TimelineAttribute.Paragraphs) { it } }
    timelineLayoutJson.lastUpdated?.let { lastUpdated { it } }
    timelineLayoutJson.displayTime?.asDisplayTime()?.let { uByte(TimelineAttribute.DisplayTime) { it } }
    timelineLayoutJson.displayRecurring?.asDisplayRecurring()?.let {
        uByte(TimelineAttribute.DisplayRecurring) { it }
    }
    timelineLayoutJson.rankAway?.let { string(TimelineAttribute.RankAway) { it } }
    timelineLayoutJson.rankHome?.let { string(TimelineAttribute.RankHome) { it } }
    timelineLayoutJson.nameAway?.let { string(TimelineAttribute.NameAway) { it } }
    timelineLayoutJson.nameHome?.let { string(TimelineAttribute.NameHome) { it } }
    timelineLayoutJson.recordAway?.let { string(TimelineAttribute.RecordAway) { it } }
    timelineLayoutJson.recordHome?.let { string(TimelineAttribute.RecordHome) { it } }
    timelineLayoutJson.scoreAway?.let { string(TimelineAttribute.ScoreAway) { it } }
    timelineLayoutJson.scoreHome?.let { string(TimelineAttribute.ScoreHome) { it } }
    timelineLayoutJson.sportsGameState?.asSportsGameState()?.let {
        uByte(TimelineAttribute.SportsGameState) { it }
    }
    timelineLayoutJson.broadcaster?.let { string(TimelineAttribute.Broadcaster) { it } }
}


@Serializable
private class PublishedMediaJson(val name: String? = null, val id: UInt? = null)

@Serializable
private class AppInfoResourcesJson(val publishedMedia: List<PublishedMediaJson> = emptyList())

@Serializable
private class AppInfoIconsJson(val resources: AppInfoResourcesJson? = null)

private val appInfoJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** publishedMedia from appinfo.json; the SDK writes the same map to layouts.json. */
internal fun appIconsFrom(appInfo: String): Map<String, UInt> = try {
    appInfoJson.decodeFromString(AppInfoIconsJson.serializer(), appInfo).resources?.publishedMedia.orEmpty()
        .filter { it.name != null && it.id != null }
        .associate { "app://images/${it.name}" to it.id!! }
} catch (e: SerializationException) {
    logger.w(e) { "Failed to parse appinfo.json" }
    emptyMap()
}

/** An app icon goes as its id without the system bit; the watch finds it in the pin's parent app. */
private fun AttributesListBuilder.icon(attribute: TimelineAttribute, code: String, appIcons: Map<String, UInt>) {
    val appIcon = appIcons[code]
    val systemIcon = TimelineIcon.fromCode(code)
    when {
        appIcon != null -> uInt(attribute) { appIcon }
        systemIcon != null -> icon(attribute) { systemIcon }
        else -> logger.w { "Unknown timeline icon: $code" }
    }
}

/** `#RRGGBB`/`#AARRGGBB`, or one of [TimelineColor]'s names. */
private fun String.asPebbleColor(): PebbleColor? {
    TimelineColor.findByName(this)?.let { return it.toPebbleColor() }
    val hex = removePrefix("#")
    val value = hex.takeIf { h -> h.all { it.digitToIntOrNull(16) != null } }?.toLongOrNull(16)
    val argb = when {
        value == null -> null
        hex.length == 6 -> value.toInt() or 0xFF000000.toInt()
        hex.length == 8 -> value.toInt()
        else -> null
    }
    if (argb == null) {
        logger.w { "Unknown color: $this" }
        return null
    }
    return argb.toPebbleColor()
}

private fun String.asSportsGameState(): UByte? = when (this) {
    "pre-game" -> 0u
    "in-game" -> 1u
    else -> {
        logger.w { "Unknown sportsGameState: $this" }
        null
    }
}

private fun String.asDisplayTime(): UByte? = when (this) {
    "none" -> 0u
    "pin" -> 1u
    else -> {
        logger.w { "Unknown displayTime: $this" }
        null
    }
}

private fun String.asDisplayRecurring(): UByte? = when (this) {
    "none" -> 0u
    "recurring" -> 1u
    else -> {
        logger.w { "Unknown displayRecurring: $this" }
        null
    }
}

@Serializable
internal data class TimelinePinJson internal constructor(
    val id: String,
    val time: Instant,
    @SerialName("duration")
    val durationMinutes: Int? = null,
    val createNotification: TimelineNotificationJson? = null,
    val updateNotification: TimelineNotificationJson? = null,
    val layout: TimelineLayoutJson,
    val reminders: List<TimelineReminderJson>? = null,
    val actions: List<TimelineActionJson>? = null,
)

@Serializable
internal data class TimelineNotificationJson internal constructor(
    val layout: TimelineLayoutJson,
    val time: Instant? = null,
    val actions: List<TimelineActionJson>? = null,
)

@Serializable
internal data class TimelineReminderJson internal constructor(
    val layout: TimelineLayoutJson,
    val time: Instant,
)

@Serializable
internal data class TimelineActionJson internal constructor(
    val title: String,
    val type: String,
    /** uint32 passed to the watchapp via launch args (openWatchApp actions only). */
    val launchCode: UInt? = null,
    /** The parent plugin's action to run, and its args (pluginAction actions only). */
    val action: String? = null,
    val args: JsonObject? = null,
    /** Asks the user for a reply (voice, emoji or one of [replies]), passed in this arg. */
    val inputArg: String? = null,
    val replies: List<String>? = null,
)

/**
 * Every layout attribute the timeline web API accepts, in one flat shape - the same way the SDK's
 * layouts.json models it. Which of these a pin actually renders is the watch's business.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class TimelineLayoutJson internal constructor(
    val type: String,
    val title: String? = null,
    val subtitle: String? = null,
    val body: String? = null,
    val shortTitle: String? = null,
    val shortSubtitle: String? = null,
    val locationName: String? = null,
    val sender: String? = null,
    val subtitleTemplateString: String? = null,
    val tinyIcon: String? = null,
    val smallIcon: String? = null,
    val largeIcon: String? = null,
    @JsonNames("foregroundColor")
    val primaryColor: String? = null,
    val secondaryColor: String? = null,
    val backgroundColor: String? = null,
    val headings: List<String>? = null,
    val paragraphs: List<String>? = null,
    val lastUpdated: Instant? = null,
    val displayTime: String? = null,
    val displayRecurring: String? = null,
    val rankAway: String? = null,
    val rankHome: String? = null,
    val nameAway: String? = null,
    val nameHome: String? = null,
    val recordAway: String? = null,
    val recordHome: String? = null,
    val scoreAway: String? = null,
    val scoreHome: String? = null,
    val sportsGameState: String? = null,
    val broadcaster: String? = null,
)
