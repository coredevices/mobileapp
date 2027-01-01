package io.rebble.libpebblecommon.database.entity

import co.touchlab.kermit.Logger
import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.SystemAppIDs.HEALTH_APP_UUID
import io.rebble.libpebblecommon.SystemAppIDs.QUIET_TIME_TOGGLE_UUID
import io.rebble.libpebblecommon.SystemAppIDs.TIMELINE_FUTURE_UUID
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.database.dao.WatchPreference
import io.rebble.libpebblecommon.database.entity.QuickLaunchSetting.Companion.toJson
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineItem.Attribute
import io.rebble.libpebblecommon.services.blobdb.DbWrite
import io.rebble.libpebblecommon.structmapper.SBoolean
import io.rebble.libpebblecommon.structmapper.SFixedList
import io.rebble.libpebblecommon.structmapper.SFixedString
import io.rebble.libpebblecommon.structmapper.SNullTerminatedString
import io.rebble.libpebblecommon.structmapper.SUByte
import io.rebble.libpebblecommon.structmapper.SUInt
import io.rebble.libpebblecommon.structmapper.SUShort
import io.rebble.libpebblecommon.structmapper.SUUID
import io.rebble.libpebblecommon.structmapper.StructMappable
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.timeline.TimelineColor
import io.rebble.libpebblecommon.timeline.toPebbleColor
import io.rebble.libpebblecommon.util.DataBuffer
import io.rebble.libpebblecommon.util.Endian
import io.rebble.libpebblecommon.util.asTimelineColor
import io.rebble.libpebblecommon.util.toPebbleColor
import io.rebble.libpebblecommon.util.toProtocolNumber
import kotlinx.datetime.LocalTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

public fun watchReceivesWatchPrefs(capabilities: Set<ProtocolCapsFlag>, config: LibPebbleConfig): Boolean =
    ProtocolCapsFlag.SupportsBlobDbVersion in capabilities && config.watchConfig.enableWatchSettingsSync

@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.WatchPrefs,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
internal data class WatchPrefItem(
    val id: String,
    val value: String,
    val timestamp: MillisecondInstant,
) : BlobDbItem {
    override fun key(): UByteArray =
        SNullTerminatedString(StructMapper(), id).toBytes()

    override fun value(params: ValueParams): UByteArray? {
        if (!params.libPebbleConfigFlow.value.watchConfig.enableWatchSettingsSync) {
            logger.d("Watch settings sync disabled")
            return null
        }
        val type = WatchPref.from(id)
        if (type == null) {
            logger.w { "Don't know how to encode watch pref key: $id" }
            return null
        }
        logger.v { "trying to insert watch pref to watch blobdb: $id / $value" }
        val bytes = try {
            when (type.type) {
                WatchPrefType.TypeString -> SNullTerminatedString(StructMapper(), value)
                    .toBytes()

                WatchPrefType.TypeUuid -> SFixedString(
                    StructMapper(),
                    value.length,
                    value
                ).toBytes()

                WatchPrefType.TypeUInt8, WatchPrefType.TypeBoolean -> SUByte(
                    StructMapper(),
                    value.toUByte().applyOffsetForSendToWatch(id, params.platform)
                ).toBytes()

                WatchPrefType.TypeUInt16 -> SUShort(
                    StructMapper(),
                    value.toUShort(),
                    endianness = Endian.Little
                ).toBytes()

                WatchPrefType.TypeUInt32 -> SUInt(
                    StructMapper(),
                    value.toUInt(),
                    endianness = Endian.Little
                ).toBytes()

                WatchPrefType.TypeSchedule -> {
                    val schedule = QuietTimeSchedule.parse(value)
                    if (schedule == null) {
                        logger.w { "Invalid schedule value: $value" }
                        null
                    } else {
                        ubyteArrayOf(
                            schedule.fromHour.toUByte(),
                            schedule.fromMinute.toUByte(),
                            schedule.toHour.toUByte(),
                            schedule.toMinute.toUByte(),
                        )
                    }
                }

                WatchPrefType.TypeQuickLaunch -> {
                    val setting = QuickLaunchSetting.fromJson(value)
                    val struct = QLMappable(
                        enabled = setting.enabled,
                        uuid = setting.uuid,
                    )
                    struct.toBytes()
                }

                WatchPrefType.TypeColor -> {
                    val color = TimelineColor.findByName(value)
                    if (color == null) {
                        logger.w { "Unknown color: $value" }
                        null
                    } else {
                        SUByte(StructMapper(), color.toPebbleColor().toProtocolNumber()).toBytes()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Error encoding watch pref record $id" }
            return null
        }
        return bytes
    }

    override fun recordHashCode(): Int = hashCode()

    override fun timestamp(): Instant {
        return timestamp.instant
    }
}

public enum class WatchPrefType {
    TypeString,
    TypeUuid,
    TypeBoolean,
    TypeUInt8,
    TypeUInt16,
    TypeUInt32,
    TypeQuickLaunch,
    TypeColor,
    TypeSchedule,
}

private val json = Json { ignoreUnknownKeys = true }
private val NULL_UUID = Uuid.parse("ffffffff-ffff-ffff-ffff-ffffffffffff")

@Serializable
public data class QuickLaunchSetting(
    val enabled: Boolean,
    val uuid: Uuid?,
) {
    public companion object {
        internal fun fromJson(str: String): QuickLaunchSetting = json.decodeFromString(str)
        internal fun QuickLaunchSetting.toJson(): String = json.encodeToString(this)
    }
}

internal class QLMappable(
    enabled: Boolean = true,
    uuid: Uuid? = null,
) : StructMappable() {
    val enabled: SBoolean = SBoolean(m, enabled)
    val uuid: SUUID = SUUID(m, uuid ?: NULL_UUID)
}

/**
 * A daily window in the watch's local time. A window whose end is before its start runs overnight
 * (e.g. 22:00 to 07:00).
 */
@Serializable
public data class QuietTimeSchedule(
    val fromHour: Int,
    val fromMinute: Int,
    val toHour: Int,
    val toMinute: Int,
) {
    public fun fromTime(): String = time(fromHour, fromMinute)
    public fun toTime(): String = time(toHour, toMinute)
    internal fun encode(): String = "${fromTime()}-${toTime()}"

    public fun contains(time: LocalTime): Boolean {
        val from = LocalTime(fromHour, fromMinute)
        val to = LocalTime(toHour, toMinute)
        return if (from < to) time >= from && time < to else time >= from || time < to
    }

    public companion object {
        private fun time(hour: Int, minute: Int): String =
            "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

        internal fun parse(value: String): QuietTimeSchedule? {
            val times = value.split('-')
            if (times.size != 2) return null
            val (from, to) = times.map { parseTime(it) ?: return null }
            return QuietTimeSchedule(from.first, from.second, to.first, to.second)
        }

        private fun parseTime(value: String): Pair<Int, Int>? {
            val parts = value.trim().split(':')
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
            val minute = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
            return hour to minute
        }
    }
}

public sealed interface WatchPref<T> {
    public val id: String
    public val displayName: String
    public val type: WatchPrefType
    public val defaultValue: T
    public fun decodeValue(value: String): T
    public fun encodeValue(value: T): String
    public fun castParent(parent: WatchPreference<*>): WatchPreference<T> = parent as WatchPreference<T>
    public val isDebugSetting: Boolean

    public companion object {
        public fun enumeratePrefs(): List<WatchPref<*>> = BoolWatchPref.entries
            .plus(QuicklaunchWatchPref.entries)
            .plus(EnumWatchPref.entries)
            .plus(ColorWatchPref.entries)
            .plus(RgbColorWatchPref.entries)
            .plus(NumberWatchPref.entries)
            .plus(ScheduleWatchPref.entries)

        public fun from(id: String): WatchPref<*>? = enumeratePrefs().find { it.id == id }
    }
}

public enum class BoolWatchPref(
    override val id: String,
    override val displayName: String,
    override val defaultValue: Boolean,
    override val isDebugSetting: Boolean = false,
) : WatchPref<Boolean> {
    TimezoneSourceIsManual("timezoneSource", "Timezone configured manually", false),
    Clock24h("clock24h", "24h clock", false),
    StandbyMode("stationaryMode", "Standby Mode", true),
    LeftHandedMode("displayOrientationLeftHanded", "Left-handed Mode", false),
    Backlight("lightEnabled", "Backlight", true),
    AmbientLightSensor("lightAmbientSensorEnabled", "Ambient Light Sensor", true),
    BacklightMotion("lightMotion", "Backlight Motion", true),
    BacklightColorDayNightEnabled("lightColorDayNightEnabled", "Change Backlight Color at Night", false),
    TimelineFutureUpPastDown("timelineFutureUpPastDown", "Timeline - Future Up, Past Down", false),
    TimelineQuickViewEnabled("timelineQuickViewEnabled", "Timeline Quick View", true),
    QuietTimeManuallyEnabled("dndManuallyEnabled", "Quiet Time - Manual", false),
    CalendarAwareQuietTime("dndSmartEnabled", "Quiet Time - Calendar Aware", false),
    QuietTimeWeekdayScheduleEnabled("dndWeekdayScheduleEnabled", "Quiet Time - Weekday Schedule", false),
    QuietTimeWeekendScheduleEnabled("dndWeekendScheduleEnabled", "Quiet Time - Weekend Schedule", false),
    AlternativeNotificationStyle("notifDesignStyle", "Alternative notification banner Style (B/W watches)", false),
    NotificationVibeDelay("notifVibeDelay", "Delay Notification Vibration", true),
    NotificationBacklight("notifBacklight", "Notifications - Backlight", true),
    RespectPhoneSilence("notifRespectPhoneSilence", "Respect Phone Do Not Disturb", false),
    NotificationDismissalSync("notifDismissalSync", "Sync Notification Dismissals", false),
    MenuScrollWrapAround("menuScrollWrapAround", "Menu Scrolling - Wrap Around", false),
    QuietTimeMotionBacklight("dndMotionBacklight", "Quiet Time - Motion Backlight", true),
    QuietTimeTouchBacklight("dndTouchBacklight", "Quiet Time - Touch Backlight", true),
    QuietTimeNotificationBacklight("dndNotificationBacklight", "Quiet Time - Notification Backlight", true),
    QuietTimeAutoDismiss("dndAutoDismiss", "Quiet Time - Auto Dismiss", false),
    MusicShowVolumeControls("musicShowVolumeControls", "Show Volume Controls", true),
    MusicShowProgressBar("musicShowProgressBar", "Show Progress Bar", true),
    MusicShowAlbumArt("musicShowAlbumArt", "Show Album Art", false),
    TouchEnabled("touchEnabled", "Touch", true),
    TouchNavigationMenu("touchNavMenuEnabled", "Touch Navigation", true),
    SpeakerMuted("speakerMuted", "Mute Speaker", false),
    QuietTimeMuteSpeaker("dndMuteSpeaker", "Quiet Time - Mute Speaker", false),
    ;

    override val type: WatchPrefType = WatchPrefType.TypeBoolean
    override fun decodeValue(value: String): Boolean = value == "1"
    override fun encodeValue(value: Boolean): String = if (value) "1" else "0"
}

public enum class QuicklaunchWatchPref(
    override val id: String,
    override val displayName: String,
    override val defaultValue: QuickLaunchSetting,
    override val isDebugSetting: Boolean = false,
) : WatchPref<QuickLaunchSetting> {
    QlUp("qlUp", "Quick Launch: Hold Up", QuickLaunchSetting(false, null)),
    QlDown("qlDown", "Quick Launch: Hold Down", QuickLaunchSetting(false, null)),
    QlSelect("qlSelect", "Quick Launch: Hold Select", QuickLaunchSetting(false, null)),
    QlBack("qlBack", "Quick Launch: Hold Back", QuickLaunchSetting(true, QUIET_TIME_TOGGLE_UUID)),
    QlComboBackUp("qlComboBackUp", "Quick Launch: Hold Combo Back+Up", QuickLaunchSetting(false, null)),
    QlComboUpDown("qlComboUpDown", "Quick Launch: Hold Combo Up+Down", QuickLaunchSetting(false, null)),
    QlSingleClickUp(
        "qlSingleClickUp",
        "Quick Launch: Tap Up",
        QuickLaunchSetting(true, HEALTH_APP_UUID)
    ),
    QlSingleClickDown(
        "qlSingleClickDown",
        "Quick Launch: Tap Down",
        QuickLaunchSetting(true, TIMELINE_FUTURE_UUID)
    ),
    ;

    override val type: WatchPrefType = WatchPrefType.TypeQuickLaunch
    override fun decodeValue(value: String): QuickLaunchSetting = try {
        QuickLaunchSetting.fromJson(value)
    } catch (e: Exception) {
        defaultValue
    }
    override fun encodeValue(value: QuickLaunchSetting): String = value.toJson()
}

public enum class ScheduleWatchPref(
    override val id: String,
    override val displayName: String,
    override val defaultValue: QuietTimeSchedule,
    override val isDebugSetting: Boolean = false,
) : WatchPref<QuietTimeSchedule> {
    QuietTimeWeekdaySchedule(
        "dndWeekdaySchedule",
        "Quiet Time - Weekday Hours",
        QuietTimeSchedule(0, 0, 6, 0),
    ),
    QuietTimeWeekendSchedule(
        "dndWeekendSchedule",
        "Quiet Time - Weekend Hours",
        QuietTimeSchedule(0, 0, 6, 0),
    ),
    DarkModeSchedule(
        "darkModeSchedule",
        "Dark Mode - Schedule",
        QuietTimeSchedule(19, 0, 7, 0),
    ),
    ;

    override val type: WatchPrefType = WatchPrefType.TypeSchedule
    override fun decodeValue(value: String): QuietTimeSchedule =
        QuietTimeSchedule.parse(value) ?: defaultValue

    override fun encodeValue(value: QuietTimeSchedule): String = value.encode()
}

public sealed interface WatchPrefEnum {
    public val code: UByte
    public val displayName: String
}

// Apply offset for obelix/etc so we can keep the same base enum in the app.
internal fun UByte.applyOffsetForSendToWatch(prefId: String, watchType: WatchType): UByte = when (prefId) {
    EnumWatchPref.SystemTextSize.id -> contentSizeToWatch(watchType)
    EnumWatchPref.NotificationTextSize.id ->
        if (this == NotificationContentSize.SameAsSystem.code) this else contentSizeToWatch(watchType)
    else -> this
}

internal fun UByte.applyOffsetForReceiveFromWatch(prefId: String, watchType: WatchType): UByte = when (prefId) {
    EnumWatchPref.SystemTextSize.id -> contentSizeFromWatch(watchType)
    EnumWatchPref.NotificationTextSize.id ->
        if (this == NotificationContentSize.SameAsSystem.code) this else contentSizeFromWatch(watchType)
    else -> this
}

private fun UByte.contentSizeToWatch(watchType: WatchType): UByte =
    (this + watchType.textSizeOffset()).toUByte()

private fun UByte.contentSizeFromWatch(watchType: WatchType): UByte =
    (this - watchType.textSizeOffset()).toUByte().let {
        // Clamp so we don't write an invalid enum value, e.g. for a new watch type
        if (it > ContentSize.Larger.code) ContentSize.Larger.code
        else if (it < ContentSize.Smaller.code) ContentSize.Smaller.code
        else it
    }

// These watch types use a different set of enum values (e.g. 1,2,3 instead of 0,1,2). So that we
// can use the same enum and map to all watch models, we offset them when writing to/from the watch.
internal fun WatchType.textSizeOffset(): UByte = when (this) {
    WatchType.EMERY -> 1u
    WatchType.GABBRO -> 1u
    else -> 0u
}

internal enum class ContentSize(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    // Note: obelix (and in future other platforms) offset this enum. See textSizeOffset()
    Smaller(0u, "Smaller"),
    Default(1u, "Default"),
    Larger(2u, "Larger"),
}

// Same sizes as ContentSize (and offset the same way), plus SameAsSystem, the firmware's
// NotificationContentSizeSystem sentinel (NumPreferredContentSizes) meaning "follow the system
// Text Size". The sentinel is platform-independent so it is NOT offset. See textSizeOffset().
internal enum class NotificationContentSize(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Smaller(0u, "Smaller"),
    Default(1u, "Default"),
    Larger(2u, "Larger"),
    SameAsSystem(4u, "Same as System"),
}

public enum class AlertMask(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    AllOff(0u, "All Off"),
    PhoneCalls(2u, "Phone Calls"),
    Other(4u, "Other"),
    AllOnLegacy(7u, "All On (Legacy)"),
    AllOn(15u, "All On"),
}

public enum class QuietTimeShowNotificationsMode(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Hide(0u, "Hide"),
    Show(1u, "Show"),
}

internal enum class LegacyVibeIntensityValue(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Low(0u, "Low"),
    Medium(1u, "Medium"),
    High(2u, "High"),
}

internal enum class VibeScore(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Disabled(1u, "Disabled"),
    StandardShortPulseLow(2u, "Standard - Low"),
    StandardLongPulseLow(3u, "Standard - Low"),
    StandardShortPulseHigh(4u, "Standard - High"),
    StandardLongPulseHigh(5u, "Standard - High"),
    Pulse(8u, "Pulse"),
    NudgeNudge(9u, "Nudge Nudge"),
    Jackhammer(10u, "Jackhammer"),
    Reveille(11u, "Reveille"),
    Mario(12u, "Mario"),
    AlarmsLPM(13u, "ALARMS LPM"),
    Gentle(14u, "Gentle"),
    DoublePulseMedium(15u, "Double Pulse Medium"),
    PebbleMorse(16u, "Pebble Morse"),
    Heartbeat(17u, "Heartbeat"),
    DoubleTap(18u, "Double Tap"),
    Wave(19u, "Wave"),
    Imperial(20u, "Imperial"),
}

private val HOURLY_DISCONNECT_VIBE_SCORES = listOf(
    VibeScore.Disabled,
    VibeScore.StandardShortPulseLow,
    VibeScore.StandardShortPulseHigh,
    VibeScore.Pulse,
    VibeScore.NudgeNudge,
    VibeScore.Jackhammer,
    VibeScore.Mario,
    VibeScore.DoublePulseMedium,
    VibeScore.PebbleMorse,
    VibeScore.Heartbeat,
    VibeScore.DoubleTap,
    VibeScore.Wave,
    VibeScore.Imperial,
)

internal enum class MenuScrollVibeBehaviour(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    NoVibe(0u, "No Vibe"),
    VibeOnWrapAround(1u, "Vibe On Wrap Around"),
    VibeOnLocked(2u, "Vibe On Locked"),
}

/** Wind is labelled separately from distance so the UK (metric, but mph wind) is expressible. */
public enum class WindUnits(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    FromDistance(0u, "Automatic"),
    KmH(1u, "km/h"),
    Mph(2u, "mph"),
    MetersPerSecond(3u, "m/s"),
    Knots(4u, "knots"),
    ;

    public fun resolved(imperialUnits: Boolean): WindUnits = when {
        this != FromDistance -> this
        imperialUnits -> Mph
        else -> KmH
    }
}

/** Temperature is labelled separately from distance so the UK (Celsius, but miles) is expressible. */
public enum class TemperatureUnits(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    FromDistance(0u, "Automatic"),
    Celsius(1u, "°C"),
    Fahrenheit(2u, "°F"),
    ;

    public fun isFahrenheit(imperialUnits: Boolean): Boolean =
        this == Fahrenheit || (this == FromDistance && imperialUnits)
}

internal enum class MotionSensitivityLevel(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    VeryLow(10u, "Very Low"),
    Low(25u, "Low"),
    MediumLow(40u, "Medium-Low"),
    Medium(55u, "Medium"),
    MediumHigh(70u, "Medium-High"),
    High(85u, "High"),
    VeryHigh(100u, "Very High"),
}

// Codes are the percent intensity values the firmware UI exposes; see
// pebble-firmware:src/fw/apps/system/settings/display.c (s_intensity_values/s_intensity_labels).
internal enum class BacklightIntensityLevel(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Low(10u, "Low"),
    Medium(25u, "Medium"),
    High(50u, "High"),
    Blinding(100u, "Blinding"),
}

// Matches BacklightTouchWake in pebble-firmware:src/fw/shell/prefs.h.
internal enum class BacklightTouchWakeMode(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    DoubleTap(0u, "Double Tap"),
    Tap(1u, "Tap"),
    Off(2u, "Off"),
}

// Matches DarkMode in pebble-firmware:src/fw/shell/prefs.h.
public enum class DarkModeSetting(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Off(0u, "Off"),
    On(1u, "On"),
    Scheduled(2u, "Schedule"),
}

// Matches LegacyAppRenderMode in pebble-firmware:src/fw/shell/prefs.h.
internal enum class LegacyAppRenderMode(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Centered(0u, "Centered"),
    ScaledNearest(1u, "Scaled (Nearest)"),
    ScaledBilinear(2u, "Scaled (Bilinear)"),
}

// Matches NotificationGroupingRange in pebble-firmware:include/pbl/services/notifications/alerts_preferences_private.h.
internal enum class NotificationGroupingRange(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Never(0u, "Never"),
    OneDay(1u, "1 Day"),
    OneWeek(2u, "1 Week"),
    All(3u, "All"),
}

// Matches NotificationStatusBarStyle in pebble-firmware:include/pbl/services/notifications/alerts_preferences_private.h.
internal enum class NotificationStatusBarStyle(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Default(0u, "Default"),
    Bold(1u, "Bold"),
    BigBold(2u, "Big & Bold"),
}

// Matches BacklightDynamicMode in pebble-firmware:src/fw/shell/prefs.h. Off disables dynamic
// scaling; the other modes select how bright the environment must get before the backlight
// ramps to max intensity (Bright ramps up earliest, Dim latest).
internal enum class BacklightDynamicMode(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Off(0u, "Off"),
    Bright(1u, "Bright"),
    Standard(2u, "Standard"),
    Dim(3u, "Dim"),
}

// Matches BacklightPreset in pebble-firmware:src/fw/shell/prefs.h. Each preset bundles the
// ambient sensor, dynamic mode, intensity and timeout settings; Advanced leaves them to be set
// individually.
public enum class BacklightPresetMode(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    MaxBrightness(0u, "Max Brightness"),
    Standard(1u, "Standard"),
    BatterySaver(2u, "Battery Saver"),
    Advanced(3u, "Advanced"),
}

// How the Timeline Quick View peek is drawn on watchfaces that don't support it. Codes match
// TimelinePeekUnsupportedFaceMode in pebble-firmware:fw/shell/prefs.h. Only watch models with
// TIMELINE_PEEK_WATCHFACE_FIT_SUPPORTED honour this; others discard the synced value.
internal enum class TimelinePeekFaceMode(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Overlay(0u, "Overlay"),
    ShiftUp(2u, "Shift Up"),
    SquishUp(1u, "Squish Up"),
}

internal enum class ActivityInsightsStyle(override val code: UByte, override val displayName: String) : WatchPrefEnum {
    Standard(0u, "Standard"),
    Playful(1u, "Playful"),
}

public enum class EnumWatchPref(
    override val id: String,
    override val displayName: String,
    override val defaultValue: WatchPrefEnum,
    public val options: List<WatchPrefEnum>,
    override val isDebugSetting: Boolean = false,
) : WatchPref<WatchPrefEnum> {
    SystemTextSize("systemTextSize", "Text Size", ContentSize.Default, ContentSize.entries),
    NotificationTextSize(
        "notifTextSize",
        "Notification Text Size",
        NotificationContentSize.Default,
        NotificationContentSize.entries,
    ),
    NotificationFilter(
        "mask",
        "Notification Filter",
        AlertMask.AllOn,
        listOf(AlertMask.AllOn, AlertMask.PhoneCalls, AlertMask.AllOff)
    ),
    QuietTimeInterruptions(
        "dndInterruptionsMask",
        "Quiet Time Interruptions",
        AlertMask.AllOff,
        listOf(AlertMask.AllOff, AlertMask.PhoneCalls)
    ),
    QuietTimeShowNotifications(
        "dndShowNotifications",
        "Quiet Time - Show Notifications",
        QuietTimeShowNotificationsMode.Show,
        QuietTimeShowNotificationsMode.entries
    ),
    LegacyVibeIntensity(
        "vibeIntensity",
        "System Vibration Intensity",
        LegacyVibeIntensityValue.High,
        LegacyVibeIntensityValue.entries
    ),
    VibeScoreNotifications(
        "vibeScoreNotifications",
        "Vibration - Notifications",
        VibeScore.NudgeNudge,
        listOf(
            VibeScore.Disabled,
            VibeScore.StandardShortPulseLow,
            VibeScore.StandardShortPulseHigh,
            VibeScore.Pulse,
            VibeScore.NudgeNudge,
            VibeScore.Jackhammer,
            VibeScore.Mario,
            VibeScore.DoublePulseMedium,
            VibeScore.PebbleMorse,
            VibeScore.Heartbeat,
            VibeScore.DoubleTap,
            VibeScore.Wave,
            VibeScore.Imperial,
        ),
    ),
    VibeScoreCalls(
        "vibeScoreIncomingCalls",
        "Vibration - Incoming Calls",
        VibeScore.Pulse,
        listOf(
            VibeScore.Disabled,
            VibeScore.StandardLongPulseLow,
            VibeScore.StandardLongPulseHigh,
            VibeScore.Pulse,
            VibeScore.NudgeNudge,
            VibeScore.Jackhammer,
            VibeScore.Mario,
            VibeScore.DoublePulseMedium,
            VibeScore.PebbleMorse,
            VibeScore.Heartbeat,
            VibeScore.DoubleTap,
            VibeScore.Wave,
            VibeScore.Imperial,
        ),
    ),
    VibeScoreAlarms(
        "vibeScoreAlarms", "Vibration - Alarms", VibeScore.Reveille,
        listOf(
            VibeScore.StandardLongPulseLow,
            VibeScore.StandardLongPulseHigh,
            VibeScore.Pulse,
            VibeScore.NudgeNudge,
            VibeScore.Jackhammer,
            VibeScore.Reveille,
            VibeScore.Mario,
            VibeScore.Gentle,
            VibeScore.DoublePulseMedium,
            VibeScore.PebbleMorse,
            VibeScore.Heartbeat,
            VibeScore.DoubleTap,
            VibeScore.Wave,
            VibeScore.Imperial,
        ),
    ),
    VibeScoreHourly(
        "vibeScoreHourly", "Vibration - Hourly Notice", VibeScore.Disabled, HOURLY_DISCONNECT_VIBE_SCORES,
    ),
    VibeScoreOnDisconnect(
        "vibeScoreOnDisconnect", "Vibration - On Disconnect", VibeScore.Disabled, HOURLY_DISCONNECT_VIBE_SCORES,
    ),
    MenuScrollVibe(
        "menuScrollVibeBehavior", "Menu Scrolling - Vibration", MenuScrollVibeBehaviour.NoVibe,
        MenuScrollVibeBehaviour.entries
    ),
    MotionSensitivity(
        id = "motionSensitivity",
        displayName = "Motion Sensitivity",
        defaultValue = MotionSensitivityLevel.Medium,
        options = MotionSensitivityLevel.entries,
        isDebugSetting = true,
    ),
    BacklightPreset(
        id = "lightPreset",
        displayName = "Backlight Preset",
        defaultValue = BacklightPresetMode.Standard,
        options = BacklightPresetMode.entries,
    ),
    BacklightIntensity(
        id = "lightIntensity",
        displayName = "Backlight Intensity",
        defaultValue = BacklightIntensityLevel.Medium,
        options = BacklightIntensityLevel.entries,
    ),
    DynamicBacklightMode(
        id = "lightDynamicMode",
        displayName = "Dynamic Backlight",
        defaultValue = BacklightDynamicMode.Standard,
        options = BacklightDynamicMode.entries,
    ),
    BacklightTouch(
        id = "lightTouch",
        displayName = "Backlight on Tap",
        defaultValue = BacklightTouchWakeMode.DoubleTap,
        options = BacklightTouchWakeMode.entries,
    ),
    WindSpeed(
        id = "unitsWind",
        displayName = "Wind Speed",
        defaultValue = WindUnits.FromDistance,
        options = WindUnits.entries,
    ),
    Temperature(
        id = "unitsTemperature",
        displayName = "Temperature",
        defaultValue = TemperatureUnits.FromDistance,
        options = TemperatureUnits.entries,
    ),
    TimelineQuickViewUnsupportedFaces(
        id = "timelineQuickViewWatchfaceFit",
        displayName = "Timeline Quick View - Unsupported Faces",
        defaultValue = TimelinePeekFaceMode.Overlay,
        options = TimelinePeekFaceMode.entries,
    ),
    DarkMode(
        id = "darkMode",
        displayName = "Dark Mode",
        defaultValue = DarkModeSetting.Off,
        options = DarkModeSetting.entries,
    ),
    LegacyAppDisplay(
        id = "legacyAppRenderMode",
        displayName = "Legacy App Display",
        defaultValue = LegacyAppRenderMode.ScaledNearest,
        options = LegacyAppRenderMode.entries,
    ),
    NotificationGrouping(
        id = "notifGroupingRange",
        displayName = "Group by Sender",
        defaultValue = NotificationGroupingRange.Never,
        options = NotificationGroupingRange.entries,
    ),
    NotificationStatusBar(
        id = "notifStatusBarStyle",
        displayName = "Notification Status Bar",
        defaultValue = NotificationStatusBarStyle.Default,
        options = NotificationStatusBarStyle.entries,
    ),
    InsightsStyle(
        id = "activityInsightsStyle",
        displayName = "Insights Style",
        defaultValue = ActivityInsightsStyle.Standard,
        options = ActivityInsightsStyle.entries,
    ),
    ;

    override val type: WatchPrefType = WatchPrefType.TypeUInt8
    override fun decodeValue(value: String): WatchPrefEnum {
        val code = value.toUByteOrNull() ?: return defaultValue
        return options.firstOrNull { it.code == code } ?: defaultValue
    }

    override fun encodeValue(value: WatchPrefEnum): String = value.code.toString()
}

public enum class NumberWatchPref(
    override val id: String,
    override val displayName: String,
    override val defaultValue: Long,
    override val type: WatchPrefType,
    public val min: Int,
    public val max: Int,
    public val unit: String,
    override val isDebugSetting: Boolean = false,
) : WatchPref<Long> {
    BacklightTimeoutMs(
        id = "lightTimeoutMs",
        displayName = "Backlight Timeout",
        defaultValue = 3000,
        type = WatchPrefType.TypeUInt32,
        min = 1,
        max = 10000,
        unit = "ms",
    ),
    AmbientLightThreshold(
        id = "lightAmbientThreshold",
        displayName = "Ambient Light Threshold",
        defaultValue = 800,
        type = WatchPrefType.TypeUInt32,
        min = 1,
        max = 4096,
        unit = "",
        isDebugSetting = true,
    ),
    TimelineQuickViewMinsBefore(
        id = "timelineQuickViewBeforeTimeMin",
        displayName = "Timeline Quick View - minutes before event",
        defaultValue = 10,
        type = WatchPrefType.TypeUInt16,
        min = 0,
        max = 30,
        unit = "minutes",
    ),
    NotificationTimeoutMs(
        id = "notifWindowTimeout",
        displayName = "Notification Timeout",
        defaultValue = 3.minutes.inWholeMilliseconds,
        type = WatchPrefType.TypeUInt32,
        min = 15.seconds.inWholeMilliseconds.toInt(),
        max = 10.minutes.inWholeMilliseconds.toInt(),
        unit = "ms",
    ),
    BacklightColorSunriseMinute(
        id = "lightColorSunriseMinute",
        displayName = "Sunrise Time",
        defaultValue = 6L * 60,
        type = WatchPrefType.TypeUInt16,
        min = 0,
        max = 1439,
        unit = "",
    ),
    BacklightColorSunsetMinute(
        id = "lightColorSunsetMinute",
        displayName = "Sunset Time",
        defaultValue = 18L * 60,
        type = WatchPrefType.TypeUInt16,
        min = 0,
        max = 1439,
        unit = "",
    ),
    ActivitySummaryMinute(
        id = "activitySummaryMinute",
        displayName = "Daily Activity Summary Time",
        defaultValue = 20L * 60 + 30,
        type = WatchPrefType.TypeUInt16,
        min = 0,
        max = 1439,
        unit = "",
    ),
    SpeakerVolume(
        id = "speakerVolume",
        displayName = "Speaker Volume",
        defaultValue = 100,
        type = WatchPrefType.TypeUInt8,
        min = 0,
        max = 100,
        unit = "%",
    ),
    ;

    override fun decodeValue(value: String): Long = value.toLongOrNull() ?: defaultValue
    override fun encodeValue(value: Long): String = value.toString()
}

public data class RgbColorPreset internal constructor(val rgb: UInt, val displayName: String)

// LED_WARM_WHITE in pebble-firmware:src/fw/drivers/led_controller.h — also the firmware
// backlight default on color-backlight boards.
private val LED_WARM_WHITE_RGB: UInt = 0x00FFBFA2u

// Quick-pick presets shown above the RGB color picker. The wire value is a free-form 24-bit
// RGB UInt — the user can also dial in any custom color via the sliders or hex field.
private val BACKLIGHT_COLOR_PRESETS = listOf(
    RgbColorPreset(0x00FF0000u, "Red"),
    RgbColorPreset(0x00FF7F00u, "Orange"),
    RgbColorPreset(0x00FFFF00u, "Yellow"),
    RgbColorPreset(0x007FFF00u, "Lime"),
    RgbColorPreset(0x0000FF00u, "Green"),
    RgbColorPreset(0x0000FFFFu, "Cyan"),
    RgbColorPreset(0x000000FFu, "Blue"),
    RgbColorPreset(0x007F00FFu, "Purple"),
    RgbColorPreset(0x00FF00FFu, "Magenta"),
    RgbColorPreset(0x00FF66CCu, "Pink"),
    RgbColorPreset(LED_WARM_WHITE_RGB, "Warm White"),
    RgbColorPreset(0x00FFFFFFu, "Cool White"),
)

public enum class RgbColorWatchPref(
    override val id: String,
    override val displayName: String,
    override val defaultValue: UInt,
    public val presets: List<RgbColorPreset>,
    override val isDebugSetting: Boolean = false,
) : WatchPref<UInt> {
    BacklightColor(
        id = "lightColor",
        displayName = "Backlight Color",
        defaultValue = LED_WARM_WHITE_RGB,
        presets = BACKLIGHT_COLOR_PRESETS,
    ),
    BacklightColorNight(
        id = "lightColorNight",
        displayName = "Night Backlight Color",
        defaultValue = LED_WARM_WHITE_RGB,
        presets = BACKLIGHT_COLOR_PRESETS,
    ),
    ;

    override val type: WatchPrefType = WatchPrefType.TypeUInt32
    override fun decodeValue(value: String): UInt = value.toUIntOrNull() ?: defaultValue
    override fun encodeValue(value: UInt): String = value.toString()
}

public enum class ColorWatchPref(
    override val id: String,
    override val displayName: String,
    override val defaultValue: TimelineColor,
    public val availableColors: List<TimelineColor>?,
    override val isDebugSetting: Boolean = false,
) : WatchPref<TimelineColor> {
    // Choosing a color not in the seelction list crashes the watch - don't sync yet
//    SettingsMenuHighlightColor(
//        "settingsMenuHighlightColor",
//        "Settings Menu Highlight Color",
//        TimelineColor.CobaltBlue,
//        availableColors = listOf(
//            TimelineColor.DarkCandyAppleRed,
//            TimelineColor.WindsorTan,
//            TimelineColor.ArmyGreen,
//            TimelineColor.DarkGreen,
//            TimelineColor.MidnightGreen,
//            TimelineColor.CobaltBlue,
//            TimelineColor.DukeBlue,
//            TimelineColor.Indigo,
//            TimelineColor.Purple,
//            TimelineColor.JazzberryJam,
//        ),
//    ),
//    AppMenuHighlightColor(
//        "appsMenuHighlightColor",
//        "App Menu Highlight Color",
//        TimelineColor.VividCerulean,
//        availableColors = listOf(
//            TimelineColor.SunsetOrange,
//            TimelineColor.ChromeYellow,
//            TimelineColor.Yellow,
//            TimelineColor.Green,
//            TimelineColor.Cyan,
//            TimelineColor.VividCerulean,
//            TimelineColor.VeryLightBlue,
//            TimelineColor.LavenderIndigo,
//            TimelineColor.Magenta,
//            TimelineColor.BrilliantRose,
//        ),
//    ),
    ThemeHighlightColor(
        "themeHighlightColor",
        "Accent Color",
        TimelineColor.VividCerulean,
        availableColors = listOf(
            TimelineColor.SunsetOrange,
            TimelineColor.ChromeYellow,
            TimelineColor.Yellow,
            TimelineColor.Green,
            TimelineColor.Cyan,
            TimelineColor.VividCerulean,
            TimelineColor.BabyBlueEyes,
            TimelineColor.LavenderIndigo,
            TimelineColor.ShockingPink,
            TimelineColor.BrilliantRose,
        ),
    ),
    ;

    override val type: WatchPrefType = WatchPrefType.TypeColor
    override fun decodeValue(value: String): TimelineColor = TimelineColor.findByName(value) ?: defaultValue
    override fun encodeValue(value: TimelineColor): String = value.identifier
}

/**
 * Not syncing right now:
- watchface (we already know what the default watchface is... or should)
- automaticTimezoneID (we set this every time we send a time message)
- qlSetupOpened
- timelineSettingsOpened
- unitsDistance (see HealthSettingsEntry)
- activityPreferences (see HealthSettingsEntry)
- activityHealthAppOpened
- activityWorkoutAppOpened
- alarmsAppOpened
- hrmPreferences (see HealthSettingsEntry)
- heartRatePreferences (see HealthSettingsEntry)
- spo2Preferences / bloodOxygenPreferences / bloodOxygenActivityPreferences (health toggles - belong with HealthSettingsEntry, not here)
- workerId (need UI to figure out which apps are eligible)
- language / langEnglish (holds a per-watch pack slot; set through LanguagePackInstaller instead)
- textStyle (legacy content size; firmware no longer reads it - superseded by systemTextSize/notifTextSize)
 */

private val logger = Logger.withTag("WatchPrefItem")

internal fun DbWrite.asWatchPrefItem(params: ValueParams): WatchPrefItem? {
    try {
        val id = key.asByteArray().decodeToString().trimEnd('\u0000')
        val type = WatchPref.from(id)
        if (type == null) {
            logger.w("Unknown watch pref type from blobdb: $id")
            return null
        }
        val strValue = try {
            when (type.type) {
                WatchPrefType.TypeString -> value.asByteArray().decodeToString().trimEnd('\u0000')
                WatchPrefType.TypeUuid -> Uuid.fromByteArray(value.asByteArray()).toString()
                WatchPrefType.TypeUInt8, WatchPrefType.TypeBoolean -> value[0].applyOffsetForReceiveFromWatch(id, params.platform)
                    .toString()

                WatchPrefType.TypeUInt16 -> SUShort(
                    StructMapper(),
                    endianness = Endian.Little
                ).apply {
                    fromBytes(
                        DataBuffer(value)
                    )
                }.get().toString()

                WatchPrefType.TypeUInt32 -> SUInt(
                    StructMapper(),
                    endianness = Endian.Little
                ).apply {
                    fromBytes(
                        DataBuffer(value)
                    )
                }.get().toString()

                WatchPrefType.TypeSchedule -> QuietTimeSchedule(
                    fromHour = value[0].toInt(),
                    fromMinute = value[1].toInt(),
                    toHour = value[2].toInt(),
                    toMinute = value[3].toInt(),
                ).encode()

                WatchPrefType.TypeQuickLaunch -> {
                    val struct = QLMappable().apply { fromBytes(DataBuffer(value)) }
                    val uuid = when (val u = struct.uuid.get()) {
                        NULL_UUID -> null
                        else -> u
                    }
                    val setting = QuickLaunchSetting(
                        enabled = struct.enabled.get(),
                        uuid = uuid,
                    )
                    setting.toJson()
                }

                WatchPrefType.TypeColor -> value.asByteArray()[0].toUByte().toPebbleColor()
                    .asTimelineColor().identifier
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Error decoding watch pref record $id" }
            return null
        }
        return WatchPrefItem(
            id = id,
            value = strValue,
            timestamp = Instant.fromEpochSeconds(timestamp.toLong()).asMillisecond(),
        )
    } catch (e: Exception) {
        logger.d("decoding watch pref record ${e.message}", e)
        return null
    }
}

private fun SFixedList<Attribute>.get(attribute: TimelineAttribute): UByteArray? =
    list.find { it.attributeId.get() == attribute.id }?.content?.get()
