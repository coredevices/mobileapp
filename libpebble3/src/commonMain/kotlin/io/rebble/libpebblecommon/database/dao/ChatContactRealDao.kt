package io.rebble.libpebblecommon.database.dao

import androidx.room.Dao
import androidx.room.Query
import io.rebble.libpebblecommon.database.entity.ChatContact
import io.rebble.libpebblecommon.database.entity.ChatContactDao
import kotlinx.coroutines.flow.Flow

@Dao
internal interface ChatContactRealDao : ChatContactDao {
    @Query("SELECT * FROM ChatContactEntity WHERE deleted = 0 ORDER BY position")
    fun getAllFlow(): Flow<List<ChatContact>>

    @Query("SELECT * FROM ChatContactEntity WHERE deleted = 0 ORDER BY position")
    suspend fun getAll(): List<ChatContact>
}
