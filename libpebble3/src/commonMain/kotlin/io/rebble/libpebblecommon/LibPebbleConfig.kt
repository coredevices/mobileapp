package io.rebble.libpebblecommon

import androidx.annotation.VisibleForTesting
import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.packets.PhoneAppVersion
import io.rebble.libpebblecommon.permissions.PermissionPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class LibPebbleConfigHolder(
    private val defaultValue: LibPebbleConfig,
    private val settings: Settings,
    private val json: Json,
) {
    private fun defaultValue(): LibPebbleConfig {
        return loadFromStorage() ?: defaultValue.also { saveToStorage(it) }
    }

    private fun loadFromStorage(): LibPebbleConfig? = settings.getStringOrNull(SETTINGS_KEY)?.let { string ->
        try {
            json.decodeFromString(string)
        } catch (e: SerializationException) {
            Logger.w("Error loading settings", e)
            null
        }
    }

    private fun saveToStorage(value: LibPebbleConfig) {
        settings.set(SETTINGS_KEY, json.encodeToString(value))
    }

    fun update(value: LibPebbleConfig) {
        saveToStorage(value)
        _config.value = value
    }

    private val _config: MutableStateFlow<LibPebbleConfig> = MutableStateFlow(defaultValue())
    val config: StateFlow<LibPebbleConfig> = _config.asStateFlow()
}

private const val SETTINGS_KEY = "libpebble.settings"

@Serializable
public data class LibPebbleConfig(
    val bleConfig: BleConfig = BleConfig(),
    val watchConfig: WatchConfig = WatchConfig(),
    val notificationConfig: NotificationConfig = NotificationConfig(),
)

public class LibPebbleConfigFlow internal constructor(public val flow: StateFlow<LibPebbleConfig>) {
    public val value: LibPebbleConfig get() = flow.value
}

@Serializable
public data class WatchConfig(
    val multipleConnectedWatchesSupported: Boolean = false,
    val lockerSyncLimitV2: Int = 50,
    val proactivelyDownloadAppUpdates: Boolean = true,
    val appUpdateDownloadWifiOnly: Boolean = true,
    val calendarPins: Boolean = true,
    val calendarReminders: Boolean = true,
    val calendarShowDeclinedEvents: Boolean = false,
    val calendarPinColors: Boolean = true,
    /**
     * Name of the vibe pattern used for every calendar reminder; the watch's own default when null.
     */
    val overrideCalendarVibePattern: String? = null,
    val ignoreMissingPrf: Boolean = false,
    val lanDevConnection: Boolean = false,
    val verboseWatchManagerLogging: Boolean = false,
    val autoResumeFirmwareUpdate: Boolean = true,
    val pkjsInspectable: Boolean = false,
    /** Android PKJS XMLHttpRequests go through the app, so their bytes are counted. */
    val pkjsRequestsThroughApp: Boolean = true,
    val emulateRemoteTimeline: Boolean = true,
    /**
     * When true, LibPebble3 will always send music state as paused, never as playing.
     *
     * This prevents music app from jumping to the top of the list.
     */
    val alwaysSendMusicPaused: Boolean = false,
    /**
     * Do AppMessages get delivered to both PKJS and (android) PebbleKit companion apps?
     */
    val appMessageToMultipleCompanions: Boolean = true,
    val enableLegacyPebbleKit: Boolean = true,
    val orderWatchfacesByLastUsed: Boolean = false,
    val unknownWatchTypePlatform: WatchType = WatchType.EMERY,
    /**
     * When true, BLE scan results include legacy classic-supporting Pebbles
     * (Aplite/Basalt/Chalk). By default these are hidden so users go through the dedicated
     * Bluetooth Classic scan instead.
     */
    val allowLegacyWatchesInBleScan: Boolean = false,
    /**
     * Intended to be a debug option to dsiable watch settings sync.
     */
    val enableWatchSettingsSync: Boolean = true,
    val musicSeekWhenAvailable: Boolean = true,
    val permissionPolicy: PermissionPolicy = PermissionPolicy.AskIfExfiltrating,
    /** When false, legacy apps keep what they had before permissions (see `isLegacyImplicit`). */
    val askLegacyAppsForPermissions: Boolean = false,
    /** Ask the watch to report which notification it is displaying. Sent on connection. */
    val notificationWindowState: Boolean = false,
    /** Copy the phone's recent messages, for the watch's Chat app to show. When turned off, the copies are deleted. */
    val syncChatHistory: Boolean = true,
)

internal class WatchConfigFlow internal constructor(val flow: StateFlow<LibPebbleConfig>) {
    val value: WatchConfig get() = flow.value.watchConfig
}

@VisibleForTesting
internal fun WatchConfig.asFlow(): WatchConfigFlow = WatchConfigFlow(MutableStateFlow(LibPebbleConfig(watchConfig = this)))

@Serializable
public data class BleConfig(
    @SerialName("reversedPpog")
    val legacyReversedPPoG: Boolean = false,
    /**
     * When false, ignore any reversed PPoG service the watch advertises and host forward PPoG
     * ourselves instead. Evaluated per connection, so it takes effect on the next reconnect.
     */
    val useReversedPpogV2: Boolean = getPlatform() == PhoneAppVersion.OSType.Android,
    val verbosePpogLogging: Boolean = false,
    /**
     * iOS only. When true, re-publish the GATT services automatically after the BT stack
     * returns to PoweredOn following a state restoration.
     */
    val republishGattServicesOnRestore: Boolean = true,
    /**
     * Android only. After a failed connection attempt, use GATT autoConnect for subsequent
     * attempts, so that the OS waits for the watch to appear instead of us retrying in a loop.
     */
    val autoConnectAfterFailure: Boolean = true,
    /**
     * iOS only. Opt the watch connection into CoreBluetooth state preservation/restoration so the
     * OS can relaunch us for central-side events. Applied once during
     * [io.rebble.libpebblecommon.connection.LibPebble3.create], because Kable's central manager can
     * only be configured before first use — changing it takes effect on the next app launch.
     *
     * Also suppresses the system "Bluetooth is off" alert: Kable sets
     * CBCentralManagerOptionShowPowerAlertKey=false whenever it passes options at all.
     */
    val centralStateRestoration: Boolean = false,
    val filterScanResultsByUuid: Boolean = true,
)

internal class BleConfigFlow(val flow: StateFlow<LibPebbleConfig>) {
    val value: BleConfig get() = flow.value.bleConfig
}

@VisibleForTesting
internal fun BleConfig.asFlow(): BleConfigFlow = BleConfigFlow(MutableStateFlow(LibPebbleConfig(bleConfig = this)))

@Serializable
public enum class PhoneUseMode { Normal, Quiet, Block }

@Serializable
public data class NotificationConfig(
    val dumpNotificationContent: Boolean = true,
    val obfuscateContent: Boolean = true,
    val sendLocalOnlyNotifications: Boolean = false,
    val storeNotifiationsForDays: Int = 7,
    val storeDisabledNotifications: Boolean = false,
    val addShowsUserInterfaceActions: Boolean = false,
    /** Fallback for older apps and for settings saved before phoneUseMode existed. */
    val alwaysSendNotifications: Boolean = true,
    /**
     * Mute all notification sounds on the phone when at least one watch is connected
     */
    val mutePhoneNotificationSoundsWhenConnected: Boolean = false,
    /**
     * Mute all call alerts on the phone when at least one watch is connected
     */
    val mutePhoneCallSoundsWhenConnected: Boolean = false,
    /** Switch to speakerphone when a call is answered from the watch (unless a headset is connected) */
    val answerCallsFromWatchOnSpeaker: Boolean = false,
    /** Drop DND-silenced notifications for watches which can't receive the RespectPhoneSilence watch pref. */
    val respectDoNotDisturb: Boolean = false,
    /** Drop notifications from apps paused by Digital Wellbeing (Android 10+). */
    val ignorePausedApps: Boolean = true,
    /**
     * Default new apps to be enabled (else they will be disabled).
     */
    val defaultAppsToEnabled: Boolean = true,
    /**
     * When [false], no notifications will be sent at all
     */
    val sendNotifications: Boolean = true,
    val sendNotificationImages: Boolean = true,
    val useAndroidVibePatterns: Boolean = false,
    val overrideDefaultVibePattern: String? = null,
    /**
     * User-defined canned responses appended to every reply action sent to the watch.
     * Shown under "Canned messages" in the watch action menu.
     */
    val cannedResponses: List<String> = listOf("Ok", "Yes", "No", "Call me", "Call you later"),
    /** Replies offered by the watch's Chat app. */
    val chatCannedResponses: List<String> = listOf("What's up?", "On the way!", "Ready?", "I'm here.", "Where are you?"),
    val phoneUseMode: PhoneUseMode = if (alwaysSendNotifications) PhoneUseMode.Normal else PhoneUseMode.Block,
) {
    // Older apps can only forward normally or block while the phone is in use.
    public fun withPhoneUseMode(mode: PhoneUseMode): NotificationConfig = copy(
        phoneUseMode = mode,
        alwaysSendNotifications = mode != PhoneUseMode.Block,
    )
}

internal class NotificationConfigFlow(val flow: StateFlow<LibPebbleConfig>) {
    val value: NotificationConfig get() = flow.value.notificationConfig
}

@VisibleForTesting
internal fun NotificationConfig.asFlow(): NotificationConfigFlow = NotificationConfigFlow(MutableStateFlow(LibPebbleConfig(notificationConfig = this)))
