package io.rebble.libpebblecommon.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatMessageDao
import io.rebble.libpebblecommon.database.entity.ChatMessageEntity
import io.rebble.libpebblecommon.database.entity.ChatNetwork
import io.rebble.libpebblecommon.database.entity.ChatNetworkDao
import io.rebble.libpebblecommon.database.entity.ChatNetworkEntity
import io.rebble.libpebblecommon.database.entity.ChatThread
import io.rebble.libpebblecommon.database.entity.ChatThreadDao
import io.rebble.libpebblecommon.database.entity.ChatThreadEntity
import kotlin.uuid.Uuid

// New rows aren't synced until updateSync puts them in the watch's window.

@Dao
internal interface ChatNetworkRealDao : ChatNetworkDao {
    @Query("SELECT sync FROM ChatNetworkEntity WHERE id = :id AND deleted = 0")
    suspend fun isSynced(id: Int): Boolean?

    @Upsert
    suspend fun upsert(entity: ChatNetworkEntity)

    suspend fun save(network: ChatNetwork) =
        upsert(ChatNetworkEntity(network.recordHashCode(), deleted = false, record = network, sync = isSynced(network.id) ?: false))

    /** Syncs the networks of the synced chats. */
    @Query("""
        UPDATE ChatNetworkEntity SET sync = NOT sync
        WHERE deleted = 0 AND sync != (id IN (SELECT networkId FROM ChatThreadEntity WHERE deleted = 0 AND sync = 1))
    """)
    suspend fun updateSync()
}

@Dao
internal interface ChatThreadRealDao : ChatThreadDao {
    @Query("SELECT * FROM ChatThreadEntity WHERE deleted = 0")
    suspend fun getAll(): List<ChatThread>

    @Query("SELECT * FROM ChatThreadEntity WHERE deleted = 0 AND sourceId = :sourceId AND sourceKey = :sourceKey")
    suspend fun getBySourceKey(sourceId: String, sourceKey: String): ChatThread?

    /** Newest first. */
    @Query("""
        SELECT c.* FROM ChatThreadEntity c
        JOIN (SELECT chatId, MAX(timestamp) AS newest FROM ChatMessageEntity WHERE deleted = 0 GROUP BY chatId) m
        ON m.chatId = c.id
        WHERE c.deleted = 0
        ORDER BY m.newest DESC
    """)
    suspend fun getWithMessages(): List<ChatThread>

    /** The source's chats whose newest message is after [sinceMs]. */
    @Query("""
        SELECT * FROM ChatThreadEntity c
        WHERE deleted = 0 AND sourceId = :sourceId AND (
            SELECT MAX(timestamp) FROM ChatMessageEntity m
            WHERE m.chatId = c.id AND m.deleted = 0
        ) > :sinceMs
    """)
    suspend fun getActiveSince(sourceId: String, sinceMs: Long): List<ChatThread>

    @Query("SELECT sync FROM ChatThreadEntity WHERE id = :id AND deleted = 0")
    suspend fun isSynced(id: Uuid): Boolean?

    @Upsert
    suspend fun upsert(entity: ChatThreadEntity)

    suspend fun save(chat: ChatThread) =
        upsert(ChatThreadEntity(chat.recordHashCode(), deleted = false, record = chat, sync = isSynced(chat.id) ?: false))

    /** Also blanks who they're with: a row stays until no watch has it. */
    @Query("""
        UPDATE ChatThreadEntity SET deleted = 1, title = '', addresses = '[]', sourceKey = ''
        WHERE sourceId = :sourceId
    """)
    suspend fun clearSource(sourceId: String)

    /** Syncs the [limit] chats with the newest messages. */
    @Query("""
        UPDATE ChatThreadEntity SET sync = NOT sync
        WHERE deleted = 0 AND sync != (id IN (
            SELECT chatId FROM ChatMessageEntity WHERE deleted = 0
            GROUP BY chatId ORDER BY MAX(timestamp) DESC, chatId LIMIT :limit
        ))
    """)
    suspend fun updateSync(limit: Int)
}

/** Messages are ordered by time then UUID, whose text sorts the same as its bytes. */
@Dao
internal interface ChatMessageRealDao : ChatMessageDao {
    /** Newest first. */
    @Query("""
        SELECT * FROM ChatMessageEntity
        WHERE deleted = 0 AND chatId = :chatId
        AND (timestamp < :beforeMs OR (timestamp = :beforeMs AND id < :beforeId))
        ORDER BY timestamp DESC, id DESC LIMIT :limit
    """)
    suspend fun getBefore(chatId: Uuid, beforeMs: Long, beforeId: Uuid, limit: Int): List<ChatMessage>

    @Query("SELECT * FROM ChatMessageEntity WHERE deleted = 0 AND chatId = :chatId")
    suspend fun getForChat(chatId: Uuid): List<ChatMessage>

    @Query("SELECT sync FROM ChatMessageEntity WHERE id = :id AND deleted = 0")
    suspend fun isSynced(id: Uuid): Boolean?

    @Upsert
    suspend fun upsert(entity: ChatMessageEntity)

    /** All or none of them. */
    @Upsert
    suspend fun upsertAll(entities: List<ChatMessageEntity>)

    private suspend fun entity(message: ChatMessage) =
        ChatMessageEntity(message.recordHashCode(), deleted = false, record = message, sync = isSynced(message.id) ?: false)

    suspend fun save(message: ChatMessage) = upsert(entity(message))

    suspend fun saveAll(messages: List<ChatMessage>) = upsertAll(messages.map { entity(it) })

    /** Also blanks their text: a row stays until no watch has it. Includes messages whose chat's row has gone. */
    @Query("""
        UPDATE ChatMessageEntity SET deleted = 1, body = '', sender = NULL
        WHERE chatId NOT IN (SELECT id FROM ChatThreadEntity WHERE sourceId != :sourceId)
    """)
    suspend fun clearSource(sourceId: String)

    @Query("""
        UPDATE ChatMessageEntity SET deleted = 1
        WHERE deleted = 0 AND id IN (
            SELECT id FROM (
                SELECT id, ROW_NUMBER() OVER (PARTITION BY chatId ORDER BY timestamp DESC, id DESC) AS position
                FROM ChatMessageEntity WHERE deleted = 0
            ) WHERE position > :limit
        )
    """)
    suspend fun markAllBeyondForDeletion(limit: Int)

    /** Syncs the [limit] newest messages of each synced chat. */
    @Query("""
        UPDATE ChatMessageEntity SET sync = NOT sync
        WHERE deleted = 0 AND sync != (id IN (
            SELECT id FROM (
                SELECT id, ROW_NUMBER() OVER (PARTITION BY chatId ORDER BY timestamp DESC, id DESC) AS position
                FROM ChatMessageEntity
                WHERE deleted = 0 AND chatId IN (SELECT id FROM ChatThreadEntity WHERE deleted = 0 AND sync = 1)
            ) WHERE position <= :limit
        ))
    """)
    suspend fun updateSync(limit: Int)
}
