package io.rebble.libpebblecommon.database

import androidx.room.AutoMigration
import androidx.room.ConstructedBy
import androidx.room.DeleteTable
import androidx.room.RenameColumn
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.russhwolf.settings.Settings
import io.rebble.libpebblecommon.chat.CHAT_FAVOURITES_SEEDED_KEY
import io.rebble.libpebblecommon.chat.IMESSAGE_RECHECKED_KEY
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.SEEDED_BONDED_KEY
import io.rebble.libpebblecommon.connection.endpointmanager.blobdb.PREF_KEY_DEVICES_HAVE_SYNCED_SETTINGS
import io.rebble.libpebblecommon.database.dao.ChatContactRealDao
import io.rebble.libpebblecommon.database.dao.ChatMessageRealDao
import io.rebble.libpebblecommon.database.dao.ChatNetworkRealDao
import io.rebble.libpebblecommon.database.dao.ChatThreadRealDao
import io.rebble.libpebblecommon.database.dao.AppDataUsageDao
import io.rebble.libpebblecommon.database.dao.CalendarDao
import io.rebble.libpebblecommon.database.dao.ContactDao
import io.rebble.libpebblecommon.database.dao.HealthDao
import io.rebble.libpebblecommon.database.dao.HealthSettingsEntryRealDao
import io.rebble.libpebblecommon.database.dao.KnownWatchDao
import io.rebble.libpebblecommon.database.dao.LockerAppPermissionDao
import io.rebble.libpebblecommon.database.dao.LockerEntryRealDao
import io.rebble.libpebblecommon.database.dao.NotificationAppRealDao
import io.rebble.libpebblecommon.database.dao.NotificationDao
import io.rebble.libpebblecommon.database.dao.NotificationRuleDao
import io.rebble.libpebblecommon.database.dao.PluginActionLogDao
import io.rebble.libpebblecommon.database.dao.TimelineNotificationRealDao
import io.rebble.libpebblecommon.database.dao.TimelinePinRealDao
import io.rebble.libpebblecommon.database.dao.TimelineReminderRealDao
import io.rebble.libpebblecommon.database.dao.VibePatternDao
import io.rebble.libpebblecommon.database.dao.WatchPrefRealDao
import io.rebble.libpebblecommon.database.dao.WeatherAppRealDao
import io.rebble.libpebblecommon.database.entity.AppPrefsEntryDao
import io.rebble.libpebblecommon.database.entity.AppPrefsEntryEntity
import io.rebble.libpebblecommon.database.entity.AppPrefsEntrySyncEntity
import io.rebble.libpebblecommon.database.entity.ChatContactEntity
import io.rebble.libpebblecommon.database.entity.ChatContactSyncEntity
import io.rebble.libpebblecommon.database.entity.ChatMessageEntity
import io.rebble.libpebblecommon.database.entity.ChatMessageSyncEntity
import io.rebble.libpebblecommon.database.entity.ChatNetworkEntity
import io.rebble.libpebblecommon.database.entity.ChatNetworkSyncEntity
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntryDao
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntryEntity
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntrySyncEntity
import io.rebble.libpebblecommon.database.entity.ChatThreadEntity
import io.rebble.libpebblecommon.database.entity.ChatThreadSyncEntity
import io.rebble.libpebblecommon.database.entity.AppDataUsageEntity
import io.rebble.libpebblecommon.database.entity.CalendarEntity
import io.rebble.libpebblecommon.database.entity.ContactEntity
import io.rebble.libpebblecommon.database.entity.HealthDataEntity
import io.rebble.libpebblecommon.database.entity.HealthSettingsEntryEntity
import io.rebble.libpebblecommon.database.entity.HealthSettingsEntrySyncEntity
import io.rebble.libpebblecommon.database.entity.HealthStatDao
import io.rebble.libpebblecommon.database.entity.HealthStatEntity
import io.rebble.libpebblecommon.database.entity.HealthStatSyncEntity
import io.rebble.libpebblecommon.database.entity.KnownWatchItem
import io.rebble.libpebblecommon.database.entity.LockerAppPermission
import io.rebble.libpebblecommon.database.entity.LockerEntryEntity
import io.rebble.libpebblecommon.database.entity.LockerEntrySyncEntity
import io.rebble.libpebblecommon.database.entity.NotificationAppItemEntity
import io.rebble.libpebblecommon.database.entity.NotificationAppItemSyncEntity
import io.rebble.libpebblecommon.database.entity.NotificationEntity
import io.rebble.libpebblecommon.database.entity.NotificationRuleEntity
import io.rebble.libpebblecommon.database.entity.OverlayDataEntity
import io.rebble.libpebblecommon.database.entity.PluginActionLogEntity
import io.rebble.libpebblecommon.database.entity.TimelineNotificationEntity
import io.rebble.libpebblecommon.database.entity.TimelineNotificationSyncEntity
import io.rebble.libpebblecommon.database.entity.TimelinePinEntity
import io.rebble.libpebblecommon.database.entity.TimelinePinSyncEntity
import io.rebble.libpebblecommon.database.entity.TimelineReminderEntity
import io.rebble.libpebblecommon.database.entity.TimelineReminderSyncEntity
import io.rebble.libpebblecommon.database.entity.VibePatternEntity
import io.rebble.libpebblecommon.database.entity.WatchPrefItemEntity
import io.rebble.libpebblecommon.database.entity.WatchPrefItemSyncEntity
import io.rebble.libpebblecommon.database.entity.WatchPrefOverrideEntity
import io.rebble.libpebblecommon.database.entity.WeatherAppEntryEntity
import io.rebble.libpebblecommon.database.entity.WeatherAppEntrySyncEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal const val DATABASE_FILENAME = "libpebble3.db"

@androidx.room.Database(
    entities = [
        KnownWatchItem::class,
        LockerEntryEntity::class,
        LockerEntrySyncEntity::class,
        TimelineNotificationEntity::class,
        TimelineNotificationSyncEntity::class,
        TimelinePinEntity::class,
        TimelinePinSyncEntity::class,
        TimelineReminderEntity::class,
        TimelineReminderSyncEntity::class,
        NotificationAppItemEntity::class,
        NotificationAppItemSyncEntity::class,
        CalendarEntity::class,
        HealthSettingsEntryEntity::class,
        HealthSettingsEntrySyncEntity::class,
        LockerAppPermission::class,
        NotificationEntity::class,
        ContactEntity::class,
        VibePatternEntity::class,
        HealthDataEntity::class,
        OverlayDataEntity::class,
        HealthStatEntity::class,
        HealthStatSyncEntity::class,
        WatchPrefItemEntity::class,
        WatchPrefItemSyncEntity::class,
        WatchPrefOverrideEntity::class,
        WeatherAppEntryEntity::class,
        WeatherAppEntrySyncEntity::class,
        AppPrefsEntryEntity::class,
        AppPrefsEntrySyncEntity::class,
        ChatContactEntity::class,
        ChatContactSyncEntity::class,
        ChatRepliesEntryEntity::class,
        ChatRepliesEntrySyncEntity::class,
        ChatNetworkEntity::class,
        ChatNetworkSyncEntity::class,
        ChatThreadEntity::class,
        ChatThreadSyncEntity::class,
        ChatMessageEntity::class,
        ChatMessageSyncEntity::class,
        NotificationRuleEntity::class,
        AppDataUsageEntity::class,
        PluginActionLogEntity::class,
    ],
    version = 60,
    autoMigrations = [
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
        AutoMigration(from = 21, to = 22),
        AutoMigration(from = 22, to = 23),
        AutoMigration(from = 23, to = 24),
        AutoMigration(from = 24, to = 25),
        AutoMigration(from = 25, to = 26),
        AutoMigration(from = 26, to = 27),
        AutoMigration(from = 27, to = 28),
        AutoMigration(from = 28, to = 29),
        AutoMigration(from = 29, to = 30, spec = AutoMigration30::class),
        AutoMigration(from = 30, to = 31),
        AutoMigration(from = 31, to = 32),
        AutoMigration(from = 32, to = 33),
        AutoMigration(from = 33, to = 34),
        AutoMigration(from = 34, to = 35),
        AutoMigration(from = 35, to = 36),
        AutoMigration(from = 36, to = 37),
        AutoMigration(from = 37, to = 38),
        AutoMigration(from = 38, to = 39),
        // 39 -> 40 is the manual MIGRATION_39_40 below.
        AutoMigration(from = 40, to = 41),
        AutoMigration(from = 41, to = 42),
        AutoMigration(from = 42, to = 43),
        AutoMigration(from = 43, to = 44),
        AutoMigration(from = 44, to = 45),
        AutoMigration(from = 45, to = 46),
        AutoMigration(from = 46, to = 47),
        AutoMigration(from = 47, to = 48, spec = AutoMigration48::class),
        AutoMigration(from = 48, to = 49),
        AutoMigration(from = 49, to = 50),
        AutoMigration(from = 50, to = 51, spec = AutoMigration51::class),
        AutoMigration(from = 51, to = 52),
        AutoMigration(from = 52, to = 53),
        AutoMigration(from = 53, to = 54, spec = AutoMigration54::class),
        AutoMigration(from = 54, to = 55),
        AutoMigration(from = 55, to = 56),
        AutoMigration(from = 56, to = 57),
        AutoMigration(from = 57, to = 58),
        AutoMigration(from = 58, to = 59),
        AutoMigration(from = 59, to = 60),
    ],
    exportSchema = true,
)
@ConstructedBy(DatabaseConstructor::class)
@TypeConverters(RoomTypeConverters::class)
internal abstract class Database : RoomDatabase() {
    abstract fun knownWatchDao(): KnownWatchDao
    abstract fun lockerEntryDao(): LockerEntryRealDao
    abstract fun notificationAppDao(): NotificationAppRealDao
    abstract fun timelineNotificationDao(): TimelineNotificationRealDao
    abstract fun timelinePinDao(): TimelinePinRealDao
    abstract fun calendarDao(): CalendarDao
    abstract fun timelineReminderDao(): TimelineReminderRealDao
    abstract fun healthSettingsDao(): HealthSettingsEntryRealDao
    abstract fun lockerAppPermissionDao(): LockerAppPermissionDao
    abstract fun notificationsDao(): NotificationDao
    abstract fun contactDao(): ContactDao
    abstract fun vibePatternDao(): VibePatternDao
    abstract fun healthDao(): HealthDao
    abstract fun healthStatDao(): HealthStatDao
    abstract fun watchPrefDao(): WatchPrefRealDao
    abstract fun weatherAppDao(): WeatherAppRealDao
    abstract fun appPrefsDao(): AppPrefsEntryDao
    abstract fun chatContactDao(): ChatContactRealDao
    abstract fun chatRepliesDao(): ChatRepliesEntryDao
    abstract fun chatNetworkDao(): ChatNetworkRealDao
    abstract fun chatThreadDao(): ChatThreadRealDao
    abstract fun chatMessageDao(): ChatMessageRealDao
    abstract fun notificationRuleDao(): NotificationRuleDao
    abstract fun appDataUsageDao(): AppDataUsageDao
    abstract fun pluginActionLogDao(): PluginActionLogDao
}

@DeleteTable(tableName = "WatchSettingsEntity")
@DeleteTable(tableName = "WatchSettingsSyncEntity")
internal class AutoMigration30 : AutoMigrationSpec

@DeleteTable(tableName = "LockerAppPermission")
internal class AutoMigration48 : AutoMigrationSpec


/** Rows from before askedAtMs prompted whenever undecided, as if asked when recorded. */
internal class AutoMigration51 : AutoMigrationSpec {
    override fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE AppPermission SET askedAtMs = requestedAtMs")
    }
}

/** Microphone is bit 0, so its old 0/1 values carry over. */
@RenameColumn(tableName = "LockerEntryEntity", fromColumnName = "microphoneGranted", toColumnName = "watchPermissions")
internal class AutoMigration54 : AutoMigrationSpec

@Suppress("NO_ACTUAL_FOR_EXPECT")
internal expect object DatabaseConstructor : RoomDatabaseConstructor<Database> {
    override fun initialize(): Database
}

// Force re-sync of all app metadata after fixing SDK version selection
internal val MIGRATION_39_40: Migration = object : Migration(39, 40) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE LockerEntrySyncEntity SET watchSynchHashcode = watchSynchHashcode + 1")
    }
}

internal fun getRoomDatabase(ctx: AppContext, settings: Settings): Database {
    if (!SystemFileSystem.exists(Path(databasePath(ctx)))) settings.forgetDatabaseState()
    return getDatabaseBuilder(ctx)
        .addMigrations(MIGRATION_39_40)
        .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
        // V7 required a full re-create.
        .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2, 3, 4, 5, 6, 7, 8, 9)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
}

/** Settings are restored from backups but the database isn't, so drop those which say what's in it. */
internal fun Settings.forgetDatabaseState() {
    val state = listOf(SEEDED_BONDED_KEY, CHAT_FAVOURITES_SEEDED_KEY, PREF_KEY_DEVICES_HAVE_SYNCED_SETTINGS, IMESSAGE_RECHECKED_KEY)
    keys.filter { key -> state.any { key == it || key.startsWith("$it.") } }.forEach { remove(it) }
}

internal expect fun databasePath(ctx: AppContext): String

internal expect fun getDatabaseBuilder(ctx: AppContext): RoomDatabase.Builder<Database>
