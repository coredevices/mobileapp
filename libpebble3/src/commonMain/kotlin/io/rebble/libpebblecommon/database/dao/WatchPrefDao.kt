package io.rebble.libpebblecommon.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.connection.PebbleIdentifier
import io.rebble.libpebblecommon.connection.WatchPrefs
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.entity.WatchPref
import io.rebble.libpebblecommon.database.entity.WatchPrefItem
import io.rebble.libpebblecommon.database.entity.WatchPrefItemDao
import io.rebble.libpebblecommon.database.entity.WatchPrefItemEntity
import io.rebble.libpebblecommon.database.entity.WatchPrefItemSyncEntity
import io.rebble.libpebblecommon.database.entity.WatchPrefOverrideEntity
import io.rebble.libpebblecommon.database.entity.asOverride
import io.rebble.libpebblecommon.database.entity.asWatchPrefItem
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import io.rebble.libpebblecommon.packets.blobdb.BlobResponse
import io.rebble.libpebblecommon.services.blobdb.DbWrite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Clock

@Dao
internal interface WatchPrefRealDao : WatchPrefItemDao {
    @Transaction
    override suspend fun handleWrite(write: DbWrite, transport: String, params: ValueParams): BlobResponse.BlobStatus {
        if (!params.libPebbleConfigFlow.value.watchConfig.enableWatchSettingsSync) {
            logger.d("Watch settings sync disabled")
            return BlobResponse.BlobStatus.DataStale
        }
        val writeItem = write.asWatchPrefItem(params)
        if (writeItem == null) {
            logger.e { "Couldn't decode watch pref item from blobdb write: $write" }
            return BlobResponse.BlobStatus.Success
        }
        logger.v { "blobdb handleWrite: $writeItem" }
        val existingOverride = getOverride(transport, writeItem.id)
        if (existingOverride != null) {
            if (writeItem.timestamp.instant <= existingOverride.timestamp.instant) {
                return BlobResponse.BlobStatus.DataStale
            }
            val override = writeItem.asOverride(transport)
            upsertOverride(override)
            markSyncedToWatch(
                WatchPrefItemSyncEntity(
                    recordId = writeItem.id,
                    transport = transport,
                    watchSynchHashcode = override.recordHashcode,
                )
            )
            return BlobResponse.BlobStatus.Success
        }
        val existingItem = getEntry(writeItem.id)
        if (existingItem == null || writeItem.timestamp.instant > existingItem.timestamp.instant) {
            insertOrReplace(writeItem)
            markSyncedToWatch(
                WatchPrefItemSyncEntity(
                    recordId = writeItem.id,
                    transport = transport,
                    watchSynchHashcode = writeItem.recordHashCode(),
                )
            )
            return BlobResponse.BlobStatus.Success
        } else {
            return BlobResponse.BlobStatus.DataStale
        }
    }

    /** As generated, but each watch gets its override in place of the global value. */
    @Query(
        """
        SELECT
            COALESCE(o.recordHashcode, e.recordHashcode) AS recordHashcode,
            e.deleted AS deleted,
            e.sync AS sync,
            e.id AS id,
            COALESCE(o.value, e.value) AS value,
            COALESCE(o.timestamp, e.timestamp) AS timestamp
        FROM WatchPrefItemEntity e
        LEFT JOIN WatchPrefOverrideEntity o ON o.id = e.id AND o.transport = :identifier
        WHERE e.deleted = 0
            AND e.sync = 1
            AND :timestampMs = :timestampMs
            AND :insertOnlyAfterMs = :insertOnlyAfterMs
            AND NOT EXISTS (
                SELECT 1
                FROM WatchPrefItemSyncEntity s
                WHERE s.recordId = e.id
                AND s.transport = :identifier
                AND s.watchSynchHashcode = COALESCE(o.recordHashcode, e.recordHashcode)
            )
        """
    )
    override fun dirtyRecordsForWatchInsert(
        identifier: String,
        timestampMs: Long,
        insertOnlyAfterMs: Long,
    ): Flow<List<WatchPrefItemEntity>>

    @Query("SELECT * FROM WatchPrefItemEntity")
    fun getAllFlow(): Flow<List<WatchPrefItem>>

    @Query("SELECT * FROM WatchPrefOverrideEntity WHERE transport = :transport")
    fun getOverridesFlow(transport: String): Flow<List<WatchPrefOverrideEntity>>

    @Query("SELECT * FROM WatchPrefOverrideEntity WHERE transport = :transport AND id = :id")
    suspend fun getOverride(transport: String, id: String): WatchPrefOverrideEntity?

    @Upsert
    suspend fun upsertOverride(override: WatchPrefOverrideEntity)

    @Query("DELETE FROM WatchPrefOverrideEntity WHERE transport = :transport AND id = :id")
    suspend fun deleteOverride(transport: String, id: String)

    /** Overrides are sent in place of the global row, so there must be one ([globalIfMissing]). */
    @Transaction
    suspend fun setOverride(transport: String, override: WatchPrefItem, globalIfMissing: WatchPrefItem) {
        if (getEntry(override.id) == null) {
            insertOrReplace(globalIfMissing)
        }
        upsertOverride(override.asOverride(transport))
    }

    companion object {
        private val logger = Logger.withTag("WatchPrefRealDao")
    }
}

public data class WatchPreference<T>(
    val pref: WatchPref<T>,
    // Only populated if non-default has been set (by phone or watch)
    val value: T?,
) {
    public fun valueOrDefault(): T = value ?: pref.defaultValue
}

internal class RealWatchPrefs(
    private val watchPrefRealDao: WatchPrefRealDao,
    private val libPebbleCoroutineScope: LibPebbleCoroutineScope,
    private val clock: Clock,
) : WatchPrefs {
    private val logger = Logger.withTag("RealWatchPrefs")
    override val watchPrefs: Flow<List<WatchPreference<*>>> = watchPrefRealDao.getAllFlow().map { dbPrefs ->
        val dbValues = dbPrefs.mapNotNull { pref ->
            val prefType = WatchPref.from(pref.id)
            if (prefType == null) {
                logger.w { "Don't know how to encode watch pref key: ${pref.id}" }
                return@mapNotNull null
            }
            prefType.toWatchPreference(pref.value)
        }
        WatchPref.enumeratePrefs().map {
            dbValues.firstOrNull { pref -> pref.pref == it } ?: WatchPreference(it, null)
        }
    }

    override fun setWatchPref(watchPref: WatchPreference<*>) {
        libPebbleCoroutineScope.launch {
            val item = watchPref.watchPrefItem(clock.now().asMillisecond())
            watchPrefRealDao.insertOrReplace(item)
        }
    }

    override fun watchPrefOverrides(watch: PebbleIdentifier): Flow<List<WatchPreference<*>>> =
        watchPrefRealDao.getOverridesFlow(watch.asString).map { overrides ->
            overrides.mapNotNull { WatchPref.from(it.id)?.toWatchPreference(it.value) }
        }

    override fun setWatchPrefOverride(watch: PebbleIdentifier, watchPref: WatchPreference<*>) {
        libPebbleCoroutineScope.launch {
            val now = clock.now().asMillisecond()
            watchPrefRealDao.setOverride(
                transport = watch.asString,
                override = watchPref.watchPrefItem(now),
                globalIfMissing = WatchPreference(watchPref.pref, null).watchPrefItem(now),
            )
        }
    }

    override fun clearWatchPrefOverride(watch: PebbleIdentifier, pref: WatchPref<*>) {
        libPebbleCoroutineScope.launch {
            watchPrefRealDao.deleteOverride(watch.asString, pref.id)
        }
    }
}

/** [this] global prefs, with [overrides] for one watch in their place. */
internal fun List<WatchPreference<*>>.withOverrides(overrides: List<WatchPreference<*>>): List<WatchPreference<*>> =
    map { global -> overrides.firstOrNull { it.pref == global.pref } ?: global }

private fun <T> WatchPref<T>.toWatchPreference(rawValue: String): WatchPreference<T> {
    return WatchPreference(
        pref = this,
        value = this.decodeValue(rawValue)
    )
}

private fun <T> WatchPreference<T>.watchPrefItem(
    timestamp: MillisecondInstant,
): WatchPrefItem {
    return WatchPrefItem(
        id = pref.id,
        value = pref.encodeValue(valueOrDefault()),
        timestamp = timestamp,
    )
}