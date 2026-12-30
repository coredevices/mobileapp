package io.rebble.libpebblecommon.notification

import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.NotificationApps
import io.rebble.libpebblecommon.connection.Vibrations
import io.rebble.libpebblecommon.database.dao.AppWithCount
import io.rebble.libpebblecommon.database.dao.ChannelAndCount
import io.rebble.libpebblecommon.database.dao.NotificationAppRealDao
import io.rebble.libpebblecommon.database.dao.NotificationDao
import io.rebble.libpebblecommon.database.dao.NotificationRuleDao
import io.rebble.libpebblecommon.database.dao.VibePatternDao
import io.rebble.libpebblecommon.database.entity.NotificationRuleEntity
import io.rebble.libpebblecommon.database.entity.ContactEntity
import io.rebble.libpebblecommon.database.entity.MuteState
import io.rebble.libpebblecommon.database.entity.NotificationEntity
import io.rebble.libpebblecommon.database.entity.VibePatternEntity
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import io.rebble.libpebblecommon.image.PebbleBitmap
import io.rebble.libpebblecommon.timeline.TimelineColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal interface NotificationListenerConnection {
    fun init(libPebble: LibPebble)
}

internal interface NotificationAppsSync {
    /** Apps kept out of [NotificationApps.notificationApps]. */
    val hiddenPackages: Set<String> get() = emptySet()

    fun init()
}

public data class VibePattern(
    val name: String,
    val pattern: List<Long>,
    val bundled: Boolean,
) {
    public companion object {
        public fun VibePattern.uIntPattern(): List<UInt> = pattern.map { it.toUInt() }
    }
}

internal class NotificationApi(
    private val notificationAppsSync: NotificationAppsSync,
    private val notificationAppDao: NotificationAppRealDao,
    private val notificationsDao: NotificationDao,
    private val libPebbleCoroutineScope: LibPebbleCoroutineScope,
    private val appContext: AppContext,
    private val vibePatternDao: VibePatternDao,
    private val notificationRuleDao: NotificationRuleDao,
) : NotificationApps, Vibrations {
    fun init() {
        notificationAppsSync.init()
    }

    override fun notificationApps(): Flow<List<AppWithCount>> =
        notificationAppDao.allAppsWithCountsFlow().map { apps ->
            apps.filter { it.app.packageName !in notificationAppsSync.hiddenPackages }
        }

    override fun notificationAppChannelCounts(packageName: String): Flow<List<ChannelAndCount>> =
        notificationsDao.channelNotificationCounts(packageName)

    override fun mostRecentNotificationsFor(
        pkg: String?,
        channelId: String?,
        contactId: String?,
        limit: Int,
    ): Flow<List<NotificationEntity>> = notificationsDao.mostRecentNotificationsFor(
        pkg = pkg,
        channelId = channelId,
        contactId = contactId,
        limit = limit,
    )

    override fun mostRecentNotificationParticipants(limit: Int): Flow<List<String>> =
        notificationsDao.mostRecentParticipants(limit).map { row -> row.flatMap { it.people } }

    override fun updateNotificationAppMuteState(packageName: String?, muteState: MuteState) {
        libPebbleCoroutineScope.launch {
            if (packageName != null) {
                notificationAppDao.updateAppMuteState(packageName, muteState)
            } else {
                notificationAppDao.updateAllAppMuteStates(muteState)
            }
        }
    }

    override fun updateNotificationAppState(
        packageName: String,
        vibePatternName: String?,
        colorName: String?,
        iconCode: String?,
    ) {
        libPebbleCoroutineScope.launch {
            notificationAppDao.updateAppState(
                packageName = packageName,
                vibePatternName = vibePatternName,
                colorName = colorName,
                iconCode = iconCode,
            )
        }
    }

    override fun updateNotificationAppAllowDuplicates(packageName: String, allowDuplicates: Boolean) {
        libPebbleCoroutineScope.launch {
            notificationAppDao.updateAppAllowDuplicates(packageName, allowDuplicates)
        }
    }

    override fun updateNotificationAppSendImages(packageName: String, sendImages: Boolean) {
        libPebbleCoroutineScope.launch {
            notificationAppDao.updateAppSendImages(packageName, sendImages)
        }
    }

    override fun updateNotificationChannelMuteState(
        packageName: String,
        channelId: String,
        muteState: MuteState,
    ) {
        libPebbleCoroutineScope.launch {
            val appEntry = notificationAppDao.getEntry(packageName) ?: return@launch
            notificationAppDao.insertOrReplace(appEntry.copy(channelGroups = appEntry.channelGroups.map { g ->
                g.copy(channels = g.channels.map { c ->
                    if (c.id == channelId) {
                        c.copy(muteState = muteState)
                    } else {
                        c
                    }
                })
            }))
        }
    }

    override fun notificationRulesForApp(packageName: String): Flow<List<NotificationRuleEntity>> =
        notificationRuleDao.getRulesForApp(packageName = packageName)

    override fun upsertNotificationRule(rule: NotificationRuleEntity) {
        libPebbleCoroutineScope.launch {
            notificationRuleDao.upsert(rule)
            rule.target?.let { notificationAppDao.bumpRulesFingerprint(it) }
        }
    }

    override fun deleteNotificationRule(rule: NotificationRuleEntity) {
        libPebbleCoroutineScope.launch {
            notificationRuleDao.deleteById(rule.id)
            rule.target?.let { notificationAppDao.bumpRulesFingerprint(it) }
        }
    }

    override fun defaultColorForApp(packageName: String): TimelineColor? =
        defaultNotificationColorFor(packageName)

    override suspend fun getAppIcon(packageName: String): PebbleBitmap? {
        return withContext(Dispatchers.IO) {
            iconFor(packageName, appContext)
        }
    }

    override fun vibePatterns(): Flow<List<VibePattern>> = vibePatternDao.getVibePatterns().map { patterns ->
        patterns.map { pattern ->
            VibePattern(
                name = pattern.name,
                pattern = pattern.pattern.map { it.toLong() },
                bundled = pattern.bundled,
            )
        }
    }

    override fun addCustomVibePattern(
        name: String,
        pattern: List<Long>,
    ) {
        libPebbleCoroutineScope.launch {
            vibePatternDao.insertOrIgnore(
                VibePatternEntity(
                    name = name,
                    pattern = pattern.map { it.toUInt() },
                    bundled = false,
                )
            )
        }
    }

    override fun deleteCustomPattern(name: String) {
        libPebbleCoroutineScope.launch {
            vibePatternDao.deleteCustomPattern(name)
        }
    }
}

internal expect fun iconFor(packageName: String, appContext: AppContext): PebbleBitmap?

internal expect fun defaultNotificationColorFor(packageName: String): TimelineColor?
