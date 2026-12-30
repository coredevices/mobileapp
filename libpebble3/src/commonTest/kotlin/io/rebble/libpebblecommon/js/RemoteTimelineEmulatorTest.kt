package io.rebble.libpebblecommon.js

import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.metadata.pbw.appinfo.TestAppInfo
import io.rebble.libpebblecommon.connection.endpointmanager.timeline.argsWithReply
import io.rebble.libpebblecommon.database.entity.BaseAttribute
import io.rebble.libpebblecommon.database.entity.PluginActionRef
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout
import io.rebble.libpebblecommon.util.PebbleColor
import io.rebble.libpebblecommon.util.TimelineAttributeFactory
import io.rebble.libpebblecommon.util.toProtocolNumber
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val json = Json { ignoreUnknownKeys = true }
private val APP_UUID = Uuid.parse("90a6af17-25ca-409f-be60-7efab77345ee")
private val PIN_UUID = Uuid.parse("9c29c20c-1c1c-43f6-9f9a-2b90a596c15e")

private fun pinFrom(pinJson: String) =
    asPin(json.decodeFromString(TimelinePinJson.serializer(), pinJson), APP_UUID, PIN_UUID, LibPebbleStrings())

private fun notificationFrom(notificationJson: String) =
    asNotification(json.decodeFromString(TimelineNotificationJson.serializer(), notificationJson), APP_UUID)

private fun List<BaseAttribute>.text(attribute: TimelineAttribute): String? =
    filterIsInstance<BaseAttribute.TextAttribute>().find { it.attribute == attribute }?.text

private fun List<BaseAttribute>.uByte(attribute: TimelineAttribute): UByte? =
    filterIsInstance<BaseAttribute.UByteAttribute>().find { it.attribute == attribute }?.value

private fun List<BaseAttribute>.color(attribute: TimelineAttribute): PebbleColor? =
    filterIsInstance<BaseAttribute.ColorAttribute>().find { it.attribute == attribute }?.color

private fun List<BaseAttribute>.icon(attribute: TimelineAttribute): TimelineIcon? =
    filterIsInstance<BaseAttribute.IconAttribute>().find { it.attribute == attribute }?.icon

class RemoteTimelineEmulatorTest {
    @Test
    fun appIconsGoAsTheirPublishedMediaIdWithoutTheSystemBit() {
        val appInfo = TestAppInfo.APP_INFO_JSON_SIMPLICITY.replace(
            "\"resources\": {",
            "\"resources\": {\"publishedMedia\": [{\"name\": \"KNIGHT\", \"id\": 3, \"glance\": \"IMAGE_MENU_ICON\"}], ",
        )
        val appIcons = appIconsFrom(appInfo)
        assertEquals(mapOf("app://images/KNIGHT" to 3u), appIcons)
        val pin = asPin(
            json.decodeFromString(
                TimelinePinJson.serializer(),
                """
                {
                  "id": "game-1",
                  "time": "2026-09-15T23:30:00Z",
                  "layout": {
                    "type": "genericPin",
                    "title": "Your move",
                    "tinyIcon": "app://images/KNIGHT",
                    "largeIcon": "app://images/NOT_PUBLISHED",
                    "smallIcon": "system://images/TIMELINE_SUN"
                  }
                }
                """.trimIndent()
            ),
            APP_UUID, PIN_UUID, LibPebbleStrings(), appIcons,
        )!!
        val attributes = pin.content.attributes
        val tiny = attributes.filterIsInstance<BaseAttribute.UIntAttribute>().single { it.attribute == TimelineAttribute.TinyIcon }
        // Little-endian 3, no 0x80000000 system bit: the watch looks it up in the app's own resources.
        assertEquals(listOf<UByte>(3u, 0u, 0u, 0u), tiny.asAttribute().content.get().toList())
        assertEquals(TimelineIcon.TimelineSun, attributes.icon(TimelineAttribute.SmallIcon))
        assertTrue(attributes.none { it.attribute == TimelineAttribute.LargeIcon })
        assertEquals(emptyMap(), appIconsFrom(TestAppInfo.APP_INFO_JSON_SIMPLICITY))
        assertEquals(emptyMap(), appIconsFrom("""{"resources": {"publishedMedia": [{"name": "NO_ID"}]}}"""))
    }

    @Test
    fun pluginActionsKeepTheirActionAndArgsOnThePhone() {
        val pin = pinFrom(
            """
            {
              "id": "task-1",
              "time": "2026-09-15T23:30:00Z",
              "layout": { "type": "genericPin", "title": "Buy milk" },
              "actions": [
                { "title": "Done", "type": "pluginAction", "action": "complete", "args": { "id": "42" } },
                { "title": "Broken", "type": "pluginAction" }
              ]
            }
            """.trimIndent()
        )!!
        val (done, remove) = pin.content.actions
        assertEquals(2, pin.content.actions.size)
        assertEquals(TimelineActionType.Generic, done.type)
        assertEquals("Done", done.attributes.text(TimelineAttribute.Title))
        assertEquals(PluginActionRef("complete", buildJsonObject { put("id", "42") }), done.pluginAction)
        assertEquals(TimelineActionType.Remove, remove.type)
        assertNull(remove.pluginAction)
    }

    @Test
    fun createNotificationIsForANewPinAndUpdateNotificationForAChangedOne() {
        fun json(title: String) = json.decodeFromString(
            TimelinePinJson.serializer(),
            """
            {
              "id": "p", "time": "2026-09-15T23:30:00Z",
              "layout": { "type": "genericPin", "title": "$title" },
              "createNotification": { "layout": { "type": "genericNotification", "title": "created" } },
              "updateNotification": { "layout": { "type": "genericNotification", "title": "updated" } }
            }
            """.trimIndent()
        )
        val first = json("a")
        val firstPin = asPin(first, APP_UUID, PIN_UUID, LibPebbleStrings())!!
        assertEquals("created", first.notificationFor(null, firstPin)?.layout?.title)
        assertNull(first.notificationFor(firstPin, asPin(first, APP_UUID, PIN_UUID, LibPebbleStrings())!!))
        val changed = json("b")
        assertEquals("updated", changed.notificationFor(firstPin, asPin(changed, APP_UUID, PIN_UUID, LibPebbleStrings())!!)?.layout?.title)
    }

    @Test
    fun aReplyActionAsksTheWatchAndPassesTheReplyInItsArg() {
        val notification = notificationFrom(
            """
            {
              "layout": { "type": "genericNotification", "title": "Chat" },
              "actions": [{ "title": "Reply", "type": "pluginAction", "action": "send", "args": { "chat": "1" },
                            "inputArg": "text", "replies": ["Yes", "No"] }]
            }
            """.trimIndent()
        )!!
        val reply = notification.content.actions.single()
        assertEquals(TimelineActionType.Response, reply.type)
        assertEquals(
            listOf("Yes", "No"),
            reply.attributes.filterIsInstance<BaseAttribute.TextListAttribute>().single().text,
        )
        val ref = reply.pluginAction!!
        val fromWatch = listOf(TimelineAttributeFactory.createTextAttribute(TimelineAttribute.Title, "On my way"))
        assertEquals(
            buildJsonObject { put("chat", "1"); put("text", "On my way") },
            ref.argsWithReply(fromWatch),
        )
        assertNull(ref.argsWithReply(emptyList()))
    }

    @Test
    fun notificationsTakeANotificationLayoutAndActions() {
        val notification = notificationFrom(
            """
            {
              "layout": { "type": "genericNotification", "title": "New task", "body": "Buy milk" },
              "actions": [{ "title": "Done", "type": "pluginAction", "action": "complete" }]
            }
            """.trimIndent()
        )!!
        assertEquals(APP_UUID, notification.content.parentId)
        assertEquals(TimelineItemLayout.GenericNotification, notification.content.layout)
        assertEquals("Buy milk", notification.content.attributes.text(TimelineAttribute.Body))
        assertEquals("complete", notification.content.actions.single().pluginAction?.action)
        assertNull(notificationFrom("""{ "layout": { "type": "genericPin", "title": "x" } }"""))
    }

    /** The pin from MOB-6823: everything below title/subtitle used to be dropped. */
    @Test
    fun sportsPinKeepsScoreboardAttributes() {
        val pin = pinFrom(
            """
            {
              "id": "sports-test-1",
              "time": "2026-09-15T23:30:00Z",
              "layout": {
                "type": "sportsPin",
                "title": "Boston Red Sox at Texas Rangers",
                "subtitle": "Top 9th",
                "tinyIcon": "system://images/TIMELINE_BASEBALL",
                "largeIcon": "system://images/TIMELINE_BASEBALL",
                "lastUpdated": "2026-09-15T23:25:00Z",
                "rankAway": "3",
                "rankHome": "8",
                "nameAway": "BOS",
                "nameHome": "TEX",
                "recordAway": "82-69",
                "recordHome": "75-76",
                "scoreAway": "2",
                "scoreHome": "4",
                "sportsGameState": "in-game",
                "broadcaster": "NBA TV"
              }
            }
            """.trimIndent()
        )!!
        assertEquals(TimelineItemLayout.SportsPin, pin.content.layout)
        val attributes = pin.content.attributes
        assertEquals("Boston Red Sox at Texas Rangers", attributes.text(TimelineAttribute.Title))
        assertEquals("Top 9th", attributes.text(TimelineAttribute.Subtitle))
        assertEquals("3", attributes.text(TimelineAttribute.RankAway))
        assertEquals("8", attributes.text(TimelineAttribute.RankHome))
        assertEquals("BOS", attributes.text(TimelineAttribute.NameAway))
        assertEquals("TEX", attributes.text(TimelineAttribute.NameHome))
        assertEquals("82-69", attributes.text(TimelineAttribute.RecordAway))
        assertEquals("75-76", attributes.text(TimelineAttribute.RecordHome))
        assertEquals("2", attributes.text(TimelineAttribute.ScoreAway))
        assertEquals("4", attributes.text(TimelineAttribute.ScoreHome))
        assertEquals("NBA TV", attributes.text(TimelineAttribute.Broadcaster))
        assertEquals(TimelineIcon.TimelineBaseball, attributes.icon(TimelineAttribute.TinyIcon))
        assertEquals(TimelineIcon.TimelineBaseball, attributes.icon(TimelineAttribute.LargeIcon))
    }

    /** uint8 on the wire, and the watch renders scores rather than names only when it isn't pre-game. */
    @Test
    fun sportsGameStateIsEncodedAsAByte() {
        fun stateOf(value: String) = pinFrom(
            """{"id":"a","time":"2026-09-15T23:30:00Z",
                "layout":{"type":"sportsPin","title":"t","sportsGameState":"$value"}}"""
        )!!.content.attributes.uByte(TimelineAttribute.SportsGameState)

        assertEquals(0u.toUByte(), stateOf("pre-game"))
        assertEquals(1u.toUByte(), stateOf("in-game"))
        assertNull(stateOf("half-time"))
    }

    @Test
    fun coloursParseFromHexAndName() {
        val pin = pinFrom(
            """
            {
              "id": "colours",
              "time": "2026-09-15T23:30:00Z",
              "layout": {
                "type": "genericPin",
                "title": "t",
                "primaryColor": "#FFFFFF",
                "secondaryColor": "IslamicGreen",
                "backgroundColor": "#AA0000"
              }
            }
            """.trimIndent()
        )!!
        val attributes = pin.content.attributes
        assertEquals(
            PebbleColor(0xFFu, 0xFFu, 0xFFu, 0xFFu),
            attributes.color(TimelineAttribute.ForegroundColor),
        )
        assertEquals(
            PebbleColor(0xFFu, 0x00u, 0xAAu, 0x00u),
            attributes.color(TimelineAttribute.SecondaryColor),
        )
        assertEquals(
            PebbleColor(0xFFu, 0xAAu, 0x00u, 0x00u),
            attributes.color(TimelineAttribute.BackgroundColor),
        )
        // ARGB2222 is what actually reaches the watch.
        assertEquals(
            0b11100000u.toUByte(),
            attributes.color(TimelineAttribute.BackgroundColor)!!.toProtocolNumber(),
        )
    }

    /** `foregroundColor` is documented as an alias for `primaryColor`. */
    @Test
    fun foregroundColorIsAnAliasForPrimaryColor() {
        val pin = pinFrom(
            """{"id":"a","time":"2026-09-15T23:30:00Z",
                "layout":{"type":"genericPin","title":"t","foregroundColor":"#FF0000"}}"""
        )!!
        assertEquals(
            PebbleColor(0xFFu, 0xFFu, 0x00u, 0x00u),
            pin.content.attributes.color(TimelineAttribute.ForegroundColor),
        )
    }

    @Test
    fun unparseableValuesAreDroppedRatherThanFailingThePin() {
        val pin = pinFrom(
            """
            {
              "id": "junk",
              "time": "2026-09-15T23:30:00Z",
              "layout": {
                "type": "genericPin",
                "title": "Survives",
                "primaryColor": "puce",
                "tinyIcon": "system://images/NOT_A_REAL_ICON",
                "displayTime": "sometimes"
              }
            }
            """.trimIndent()
        )!!
        val attributes = pin.content.attributes
        assertEquals("Survives", attributes.text(TimelineAttribute.Title))
        assertNull(attributes.color(TimelineAttribute.ForegroundColor))
        assertNull(attributes.icon(TimelineAttribute.TinyIcon))
        assertNull(attributes.uByte(TimelineAttribute.DisplayTime))
    }

    @Test
    fun weatherPinKeepsLocationAndDisplayTime() {
        val pin = pinFrom(
            """
            {
              "id": "weather-1",
              "time": "2026-09-15T23:30:00Z",
              "layout": {
                "type": "weatherPin",
                "title": "Sunny",
                "subtitle": "22C",
                "locationName": "London",
                "shortTitle": "Sun",
                "shortSubtitle": "22C",
                "displayTime": "none",
                "tinyIcon": "system://images/TIMELINE_SUN"
              }
            }
            """.trimIndent()
        )!!
        assertEquals(TimelineItemLayout.WeatherPin, pin.content.layout)
        val attributes = pin.content.attributes
        assertEquals("London", attributes.text(TimelineAttribute.LocationName))
        assertEquals("Sun", attributes.text(TimelineAttribute.ShortTitle))
        assertEquals("22C", attributes.text(TimelineAttribute.ShortSubtitle))
        assertEquals(0u.toUByte(), attributes.uByte(TimelineAttribute.DisplayTime))
    }

    @Test
    fun calendarPinKeepsSenderAndRecurrence() {
        val pin = pinFrom(
            """
            {
              "id": "cal-1",
              "time": "2026-09-15T23:30:00Z",
              "layout": {
                "type": "calendarPin",
                "title": "Standup",
                "locationName": "Room 3",
                "sender": "Ada",
                "displayRecurring": "recurring"
              }
            }
            """.trimIndent()
        )!!
        assertEquals(TimelineItemLayout.CalendarPin, pin.content.layout)
        val attributes = pin.content.attributes
        assertEquals("Room 3", attributes.text(TimelineAttribute.LocationName))
        assertEquals("Ada", attributes.text(TimelineAttribute.Sender))
        assertEquals(1u.toUByte(), attributes.uByte(TimelineAttribute.DisplayRecurring))
    }

    /** Reminders go through the same layout mapping as their parent pin. */
    @Test
    fun remindersGetLayoutAttributesToo() {
        val reminder = asReminder(
            json.decodeFromString(
                TimelineReminderJson.serializer(),
                """{"time":"2026-09-15T23:15:00Z",
                    "layout":{"type":"genericReminder","title":"Soon","locationName":"Room 3"}}""",
            ),
            PIN_UUID,
            LibPebbleStrings(),
        )!!
        assertEquals(TimelineItemLayout.GenericReminder, reminder.content.layout)
        assertEquals("Soon", reminder.content.attributes.text(TimelineAttribute.Title))
        assertEquals("Room 3", reminder.content.attributes.text(TimelineAttribute.LocationName))
    }

    @Test
    fun unknownLayoutTypeIsRejected() {
        assertNull(
            pinFrom(
                """{"id":"a","time":"2026-09-15T23:30:00Z","layout":{"type":"spacePin","title":"t"}}"""
            )
        )
    }

    /**
     * [BaseAttribute.asAttribute] is where a text attribute with no declared max length blows up,
     * and it only runs when the pin is serialised for blobdb - long after the mapping above.
     */
    @Test
    fun everyMappedAttributeSurvivesSerialisationToTheWatch() {
        val pin = pinFrom(
            """
            {
              "id": "everything",
              "time": "2026-09-15T23:30:00Z",
              "duration": 60,
              "layout": {
                "type": "sportsPin",
                "title": "t", "subtitle": "s", "body": "b",
                "shortTitle": "st", "shortSubtitle": "ss",
                "locationName": "here", "sender": "me",
                "subtitleTemplateString": "{time_diff}",
                "tinyIcon": "system://images/TIMELINE_BASEBALL",
                "smallIcon": "system://images/TIMELINE_BASEBALL",
                "largeIcon": "system://images/TIMELINE_BASEBALL",
                "primaryColor": "#FFFFFF", "secondaryColor": "#000000",
                "backgroundColor": "#AA0000",
                "headings": ["h1"], "paragraphs": ["p1"],
                "lastUpdated": "2026-09-15T23:25:00Z",
                "displayTime": "pin", "displayRecurring": "recurring",
                "rankAway": "3", "rankHome": "8",
                "nameAway": "BOS", "nameHome": "TEX",
                "recordAway": "82-69", "recordHome": "75-76",
                "scoreAway": "2", "scoreHome": "4",
                "sportsGameState": "in-game", "broadcaster": "NBA TV"
              }
            }
            """.trimIndent()
        )!!
        val attributes = pin.content.attributes
        assertEquals(29, attributes.size)
        attributes.forEach { it.asAttribute() }
    }

    /** Every text attribute needs a max length, or [BaseAttribute.asAttribute] rejects it. */
    @Test
    fun textAttributesDeclareAMaxLength() {
        val textAttributes = listOf(
            TimelineAttribute.Title,
            TimelineAttribute.Subtitle,
            TimelineAttribute.Body,
            TimelineAttribute.ShortTitle,
            TimelineAttribute.ShortSubtitle,
            TimelineAttribute.LocationName,
            TimelineAttribute.Sender,
            TimelineAttribute.SubtitleTemplateString,
            TimelineAttribute.RankAway,
            TimelineAttribute.RankHome,
            TimelineAttribute.NameAway,
            TimelineAttribute.NameHome,
            TimelineAttribute.RecordAway,
            TimelineAttribute.RecordHome,
            TimelineAttribute.ScoreAway,
            TimelineAttribute.ScoreHome,
            TimelineAttribute.Broadcaster,
        )
        textAttributes.forEach {
            assertTrue(it.maxLength > 0, "$it has no max length, so it cannot hold text")
        }
    }

    /** Every icon code we advertise has to match the id the firmware resolves. */
    @Test
    fun timelineIconCodesAreUnique() {
        val codes = TimelineIcon.entries.map { it.code }
        assertEquals(codes.size, codes.toSet().size)
        val ids = TimelineIcon.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(TimelineIcon.entries.all { it.code.startsWith("system://images/") })
    }
}
