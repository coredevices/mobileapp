package coredevices.pebble.actions

/**
 * High-level Pebble actions that can be implemented per platform (iOS, Android, etc.).
 */
interface PebbleAppActions {
    fun launchApp(uuid: String)
}

interface PebbleNotificationActions {
    fun sendSimpleNotification(title: String, body: String)
    fun sendDetailedNotification(
        title: String,
        body: String,
        colorName: String?,
        iconCode: String?,
    )

    fun setAppMuteState(packageName: String, mute: Boolean)
    fun setNotificationBacklight(enabled: Boolean)
    fun setNotificationFilter(alertMaskName: String)
}

interface PebbleQuietTimeActions {
    fun setQuietTimeEnabled(enabled: Boolean)
    fun setQuietTimeShowNotifications(show: Boolean)
    fun setQuietTimeInterruptions(alertMaskName: String)
}

interface PebbleTimelineActions {
    /**
     * Builds a pin from individual parameters (generating a UUID internally), inserts it, and
     * returns the generated pin ID.
     *
     * @param epochSeconds Unix timestamp for the pin. Uses current time if null or <= 0.
     */
    fun insertTimelinePinRich(
        appUuid: String,
        title: String,
        body: String,
        subtitle: String?,
        iconCode: String?,
        epochSeconds: Long?,
    ): String = ""
    fun deleteTimelinePin(appUuid: String, pinId: String)
}

data class KnownWatchShortcutItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
)

interface PebbleWatchInfoActions {
    suspend fun getWatchBatteryLevel(): Int?
    suspend fun isWatchConnected(): Boolean
    suspend fun getConnectedWatchName(): String?
    suspend fun getWatchScreenshotBase64(): String
    /** Returns the watch screenshot as raw PNG bytes, or null on failure. */
    suspend fun getWatchScreenshotBytes(): ByteArray? = null
    fun setBacklightMotion(enabled: Boolean)
    suspend fun getKnownWatches(): List<KnownWatchShortcutItem>
    suspend fun disconnectCurrentWatch(): Boolean
    suspend fun connectWatch(identifier: String): Boolean
}

interface PebbleHealthActions {
    suspend fun getHealthStatsJson(): String
    suspend fun syncToAppleHealth(): Boolean
}

