package io.rebble.libpebblecommon.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RewriteQueriesToDropUnusedColumns
import androidx.room.Transaction
import io.rebble.libpebblecommon.database.entity.LockerEntry
import io.rebble.libpebblecommon.database.entity.LockerEntryDao
import io.rebble.libpebblecommon.database.entity.LockerEntryEntity
import io.rebble.libpebblecommon.locker.AppType
import kotlinx.coroutines.flow.Flow
import kotlin.uuid.Uuid

@Dao
internal interface LockerEntryRealDao : LockerEntryDao {
    @Query("""
        SELECT * FROM LockerEntryEntity
        WHERE deleted = 0
        AND type = :type
        AND (:searchQuery IS NULL OR title LIKE '%' || :searchQuery || '%' OR developerName LIKE '%' || :searchQuery || '%')
        ORDER BY orderIndex ASC, title ASC
        LIMIT :limit
    """)
    fun getAllFlow(type: String, searchQuery: String?, limit: Int): Flow<List<LockerEntry>>

    @Query("""
        SELECT id FROM LockerEntryEntity
        WHERE deleted = 0
    """)
    fun getAllUuidsFlow(): Flow<List<Uuid>>

    @Query("""
        SELECT * FROM LockerEntryEntity
        WHERE deleted = 0 AND pluginManifest IS NOT NULL
    """)
    fun getPluginEntriesFlow(): Flow<List<LockerEntry>>

    @Query("""
        SELECT * FROM LockerEntryEntity
        WHERE deleted = 0 AND pluginManifest IS NOT NULL
        AND (:searchQuery IS NULL OR title LIKE '%' || :searchQuery || '%' OR developerName LIKE '%' || :searchQuery || '%')
        ORDER BY orderIndex ASC, title ASC
        LIMIT :limit
    """)
    fun getPluginEntriesFlow(searchQuery: String?, limit: Int): Flow<List<LockerEntry>>

    @Query("""
        SELECT id FROM LockerEntryEntity
        WHERE deleted = 0
        AND type = :type
        ORDER BY orderIndex ASC
        LIMIT :limit
    """)
    fun getAppOrderFlow(type: String, limit: Int): Flow<List<Uuid>>

    data class DbAppBasicProperties(
        val id: Uuid,
        val title: String,
        val type: String,
        val developerName: String,
        val orderIndex: Int,
        val active: Boolean,
        val grantedPermissions: List<String>?,
        val sideloaded: Boolean,
        val systemApp: Boolean,
    )

    @Query("""
        SELECT * FROM LockerEntryEntity WHERE deleted = 0
    """)
    @RewriteQueriesToDropUnusedColumns
    fun getAllBasicInfoFlow(): Flow<List<DbAppBasicProperties>>

    @Query("""
        SELECT * FROM LockerEntryEntity WHERE deleted = 0
    """)
    @RewriteQueriesToDropUnusedColumns
    suspend fun getAllBasicInfo(): List<DbAppBasicProperties>

    @Query("""
        SELECT * FROM LockerEntryEntity WHERE deleted = 0
    """)
    suspend fun getAll(): List<LockerEntry>

    @Query("""
        SELECT * FROM LockerEntryEntity WHERE deleted = 0 AND id IN (:ids)
    """)
    fun getEntriesFlow(ids: List<Uuid>): Flow<List<LockerEntry>>

    @Query("""
        UPDATE LockerEntryEntity
        SET watchPermissions = :permissions, recordHashcode = :hashcode
        WHERE id = :id AND watchPermissions != :permissions
    """)
    suspend fun updateWatchPermissions(id: Uuid, permissions: Int, hashcode: Int)

    /** Apps missing from [permissions] have none. */
    @Transaction
    suspend fun syncWatchPermissions(permissions: Map<Uuid, Int>) {
        getAll().forEach { entry ->
            val bits = permissions[entry.id] ?: 0
            if (entry.watchPermissions != bits) {
                updateWatchPermissions(entry.id, bits, entry.copy(watchPermissions = bits).recordHashCode())
            }
        }
    }

    @Transaction
    suspend fun insertOrReplaceAndOrder(entry: LockerEntry, syncLimit: Int) {
        insertOrReplace(entry.asEntity())
        updateOrder(entry.type)
        updateSync(syncLimit)
    }

    @Transaction
    suspend fun insertOrReplaceAndOrder(entries: List<LockerEntry>, syncLimit: Int) {
        insertOrReplaceAll(entries.map { it.asEntity() })
        AppType.entries.forEach {
            updateOrder(it.code)
        }
        updateSync(syncLimit)
    }

    /** Inserts [entry] at [nextId]'s position, moving that app and the ones after it down one. */
    @Transaction
    suspend fun insertBefore(entry: LockerEntry, nextId: Uuid, syncLimit: Int) {
        val orderIndex = getEntry(nextId)?.orderIndex ?: entry.orderIndex
        incrementOrderIndexes(orderIndex, Int.MAX_VALUE, entry.type)
        insertOrReplaceAndOrder(entry.copy(orderIndex = orderIndex), syncLimit)
    }

    @Transaction
    suspend fun setOrder(id: Uuid, orderIndex: Int, syncLimit: Int) {
        val entry = getEntry(id) ?: return
        val oldOrder = entry.orderIndex
        if (oldOrder > orderIndex) {
            incrementOrderIndexes(orderIndex, oldOrder, entry.type)
        } else {
            decrementOrderIndexes(oldOrder, orderIndex, entry.type)
        }
        updateOrder(id, orderIndex)
        updateOrder(entry.type)
        updateSync(syncLimit)
    }

    @Query("""
        UPDATE LockerEntryEntity
        SET orderIndex = :orderIndex
        WHERE id = :id
    """)
    suspend fun updateOrder(id: Uuid, orderIndex: Int)

    @Query("""
        UPDATE LockerEntryEntity
        SET orderIndex = orderIndex + 1
        WHERE orderIndex BETWEEN :fromIndex AND :toIndex AND type = :type;
    """)
    suspend fun incrementOrderIndexes(fromIndex: Int, toIndex: Int, type: String)

    @Query("""
        UPDATE LockerEntryEntity
        SET orderIndex = orderIndex - 1
        WHERE orderIndex BETWEEN :fromIndex AND :toIndex AND type = :type;
    """)
    suspend fun decrementOrderIndexes(fromIndex: Int, toIndex: Int, type: String)


    @Query("""
        WITH Ordered AS (
            SELECT
                id,
                ROW_NUMBER() OVER (ORDER BY orderIndex ASC, title ASC) - 1 AS new_order
            FROM LockerEntryEntity
            WHERE deleted = 0
            AND type = :type
        )
        UPDATE LockerEntryEntity
        SET orderIndex = (
            SELECT new_order
            FROM Ordered
            WHERE Ordered.id = LockerEntryEntity.id
        )
        WHERE LockerEntryEntity.id IN (SELECT id FROM Ordered)
        AND orderIndex IS NOT (
            SELECT new_order
            FROM Ordered
            WHERE Ordered.id = LockerEntryEntity.id
        )
    """)
    suspend fun updateOrder(type: String)

    @Query("""
        UPDATE LockerEntryEntity
        SET sync = CASE
            WHEN systemApp = 1 THEN 0
            WHEN type = 'plugin' THEN 0
            WHEN orderIndex < :syncLimit THEN 1
            WHEN EXISTS (
                SELECT 1 FROM WatchPrefItemEntity
                WHERE WatchPrefItemEntity.id LIKE 'ql%'
                AND WatchPrefItemEntity.value LIKE '%"enabled":true%'
                AND WatchPrefItemEntity.value LIKE '%"' || LockerEntryEntity.id || '"%'
            ) THEN 1
            ELSE 0
        END
    """)
    suspend fun updateSync(syncLimit: Int)

    @Query("""
        UPDATE LockerEntryEntity
        SET active = 1
        WHERE id = :uuid
        AND active != 1
    """)
    suspend fun _setActiveForUuid(uuid: String)

    @Query("""
        UPDATE LockerEntryEntity
        SET active = 0
        WHERE id != :uuid
        AND active = 1
    """)
    suspend fun _setNonActiveExceptUuid(uuid: String)

    @Transaction
    suspend fun setActive(uuid: Uuid) {
        _setNonActiveExceptUuid(uuid.toString())
        _setActiveForUuid(uuid.toString())
    }

    @Query("""
        SELECT * FROM LockerEntryEntity
        WHERE active = 1
        AND type = 'watchface'
        LIMIT 1
    """)
    fun getActiveWatchface(): Flow<LockerEntry?>
}

private fun LockerEntry.asEntity() = LockerEntryEntity(recordHashcode = recordHashCode(), deleted = false, record = this)
