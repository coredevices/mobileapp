package io.rebble.libpebblecommon.database.dao

import coredev.BlobDatabase
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigFlow
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.entity.BoolWatchPref
import io.rebble.libpebblecommon.database.entity.WatchPrefItem
import io.rebble.libpebblecommon.database.entity.WatchPrefItemSyncEntity
import io.rebble.libpebblecommon.database.inMemoryDatabase
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.packets.blobdb.BlobResponse
import io.rebble.libpebblecommon.services.FirmwareVersion
import io.rebble.libpebblecommon.services.blobdb.DbWrite
import io.rebble.libpebblecommon.services.blobdb.WriteType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

private const val WATCH_A = "watch-a"
private const val WATCH_B = "watch-b"
private val PREF = BoolWatchPref.Clock24h
private val T1 = Instant.fromEpochSeconds(1_800_000_000)
private val T2 = Instant.fromEpochSeconds(1_800_000_100)
private val T3 = Instant.fromEpochSeconds(1_800_000_200)

private val PARAMS = ValueParams(
    platform = WatchType.BASALT,
    capabilities = emptySet(),
    firmwareVersion = FirmwareVersion(
        stringVersion = "v0.0.0",
        timestamp = Instant.DISTANT_PAST,
        major = 0,
        minor = 0,
        patch = 0,
        suffix = null,
        gitHash = "",
        isRecovery = false,
        isDualSlot = false,
        isSlot0 = false,
    ),
    libPebbleConfigFlow = LibPebbleConfigFlow(MutableStateFlow(LibPebbleConfig())),
)

/** Runs against a real SQLite database. */
class WatchPrefOverrideTest {
    private val db = inMemoryDatabase()
    private val dao = db.watchPrefDao()

    @After
    fun close() {
        db.close()
    }

    private fun item(value: Boolean, time: Instant) =
        WatchPrefItem(id = PREF.id, value = PREF.encodeValue(value), timestamp = time.asMillisecond())

    private suspend fun dirty(watch: String) = dao.dirtyRecordsForWatchInsert(watch, 0, 0).first()

    private suspend fun markSynced(watch: String) {
        dirty(watch).forEach {
            dao.markSyncedToWatch(WatchPrefItemSyncEntity(it.record.id, watch, it.recordHashcode))
        }
    }

    private fun watchWrite(value: Boolean, time: Instant): DbWrite {
        val item = item(value, time)
        return DbWrite(
            token = 1.toUShort(),
            database = BlobDatabase.WatchPrefs,
            timestamp = time.epochSeconds.toUInt(),
            key = item.key(),
            value = item.value(PARAMS)!!,
            writeType = WriteType.Write,
        )
    }

    @Test
    fun overrideIsOnlySentToItsWatch() = runTest {
        dao.insertOrReplace(item(false, T1))
        dao.setOverride(WATCH_A, item(true, T2), globalIfMissing = item(false, T2))

        assertEquals(PREF.encodeValue(true), dirty(WATCH_A).single().record.value)
        assertEquals(PREF.encodeValue(false), dirty(WATCH_B).single().record.value)
    }

    @Test
    fun overrideWithoutGlobalValueAddsTheDefault() = runTest {
        dao.setOverride(WATCH_A, item(true, T2), globalIfMissing = item(PREF.defaultValue, T2))

        assertEquals(PREF.encodeValue(true), dirty(WATCH_A).single().record.value)
        assertEquals(PREF.encodeValue(PREF.defaultValue), dirty(WATCH_B).single().record.value)
    }

    @Test
    fun clearingOverrideResendsGlobalValue() = runTest {
        dao.insertOrReplace(item(false, T1))
        dao.setOverride(WATCH_A, item(true, T2), globalIfMissing = item(false, T2))
        markSynced(WATCH_A)
        assertTrue(dirty(WATCH_A).isEmpty())

        dao.deleteOverride(WATCH_A, PREF.id)

        assertEquals(PREF.encodeValue(false), dirty(WATCH_A).single().record.value)
    }

    @Test
    fun watchWriteUpdatesItsOverrideAndLeavesGlobalValue() = runTest {
        dao.insertOrReplace(item(true, T1))
        dao.setOverride(WATCH_A, item(true, T2), globalIfMissing = item(true, T2))

        assertEquals(BlobResponse.BlobStatus.Success, dao.handleWrite(watchWrite(false, T3), WATCH_A, PARAMS))

        assertEquals(PREF.encodeValue(false), dao.getOverride(WATCH_A, PREF.id)?.value)
        assertEquals(PREF.encodeValue(true), dao.getEntry(PREF.id)?.value)
        assertTrue(dirty(WATCH_A).isEmpty())
    }

    @Test
    fun watchWriteWithoutOverrideUpdatesGlobalValue() = runTest {
        dao.insertOrReplace(item(false, T1))
        dao.setOverride(WATCH_A, item(false, T2), globalIfMissing = item(false, T2))

        assertEquals(BlobResponse.BlobStatus.Success, dao.handleWrite(watchWrite(true, T3), WATCH_B, PARAMS))

        assertEquals(PREF.encodeValue(true), dao.getEntry(PREF.id)?.value)
        assertEquals(PREF.encodeValue(false), dirty(WATCH_A).single().record.value)
    }
}
