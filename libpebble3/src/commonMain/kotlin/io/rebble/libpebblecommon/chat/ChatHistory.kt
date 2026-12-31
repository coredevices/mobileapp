package io.rebble.libpebblecommon.chat

import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.LibPebbleAnalytics
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.dao.ChatContactRealDao
import io.rebble.libpebblecommon.database.dao.ChatMessageRealDao
import io.rebble.libpebblecommon.database.dao.ChatNetworkRealDao
import io.rebble.libpebblecommon.database.dao.ChatThreadRealDao
import io.rebble.libpebblecommon.database.entity.ChatContact
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatNetwork
import io.rebble.libpebblecommon.database.entity.ChatThread
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** The result codes of the watch's Chat endpoint. */
internal enum class ChatResult(val code: UByte) {
    Ok(0u),
    Unsupported(1u),
    NotFound(2u),
    Failed(3u),
    NeedsSetup(4u),
    NeedsPermission(5u),
}

internal data class ChatMessagePage(val messages: List<ChatMessage>, val hasMore: Boolean)

/** An action to open a notification's chat. Without a [chatId], the watch asks for the chat once the action is used. */
internal data class ChatLink(val chatId: Uuid?)

/** Copies the chats of every [ChatSource] into our database, which syncs the most recent ones to watches. */
internal class ChatHistory(
    private val networkDao: ChatNetworkRealDao,
    private val threadDao: ChatThreadRealDao,
    private val messageDao: ChatMessageRealDao,
    private val contactDao: ChatContactRealDao,
    private val sources: List<ChatSource>,
    private val scope: LibPebbleCoroutineScope,
    private val analytics: LibPebbleAnalytics,
    private val clock: Clock,
    private val config: WatchConfigFlow,
) {
    private val logger = Logger.withTag("ChatHistory")

    /** By source id. Held for a whole read, so that an older read is never merged after a newer one. */
    private val refreshLocks = sources.associate { it.id to Mutex() }
    private val writeLock = Mutex()

    /** When each source's last successful read started, by its id. Used under [writeLock]. */
    private val lastReads = mutableMapOf<String, Instant>()

    /** Sends in progress: their copy can turn up in a read before the send returns. */
    private val pendingSends = mutableListOf<ChatMessage>()

    /** When off, nothing of the phone's messages is kept. Checked under [writeLock] before saving any. */
    private val enabled: Boolean get() = config.value.syncChatHistory

    fun init() {
        if (sources.isEmpty()) return
        scope.launch {
            config.flow.map { it.watchConfig.syncChatHistory }.distinctUntilChanged().collectLatest { enabled ->
                if (!enabled) return@collectLatest sources.forEach { clear(it) }
                coroutineScope {
                    sources.forEach { source ->
                        launch {
                            var older: Job? = null
                            source.changes.conflate().collect {
                                if (refresh(source) == ChatResult.Ok && older?.isActive != true) {
                                    older = this@coroutineScope.launch { recheckOlder(source) }
                                }
                            }
                        }
                    }
                }
            }
        }
        scope.launch {
            contactDao.getAllFlow().collect { writeLock.withLock { linkFavourites(it) } }
        }
    }

    private suspend fun clear(source: ChatSource) = withContext(NonCancellable) {
        writeLock.withLock {
            lastReads -= source.id
            source.cleared()
            messageDao.clearSource(source.id)
            threadDao.clearSource(source.id)
            updateWindow()
        }
    }

    /** iOS: a watch received a notification from [appId]. */
    fun notificationPosted(appId: String) = sources.forEach { it.notificationPosted(appId) }

    /** Ok if any source could be read, or history is off. Unless [force], a source isn't read again within its cooldown. */
    suspend fun refresh(force: Boolean = false): ChatResult = coroutineScope {
        if (!enabled) return@coroutineScope ChatResult.Ok
        val results = sources.map { async { refresh(it, if (force) Duration.ZERO else it.cooldown) } }.awaitAll()
        if (ChatResult.Ok in results) ChatResult.Ok else results.firstOrNull() ?: ChatResult.Unsupported
    }

    private suspend fun refresh(source: ChatSource, cooldown: Duration = Duration.ZERO): ChatResult {
        val requestedAt = clock.now()
        return refreshLocks.getValue(source.id).withLock {
            // Another request's read can have finished while waiting for the lock.
            val lastRead = writeLock.withLock { lastReads[source.id] }
            if (lastRead != null && lastRead > requestedAt - cooldown) ChatResult.Ok else read(source)
        }
    }

    private suspend fun read(source: ChatSource): ChatResult {
        val startedAt = clock.now()
        return try {
            when (val read = source.readChats(WATCH_CHATS, WATCH_MESSAGES)) {
                is ChatRead.Failed -> {
                    if (read.result == ChatResult.NeedsPermission) clear(source)
                    read.result
                }
                is ChatRead.Success -> {
                    // A disconnect cancels the watch's request, but mustn't leave this half done.
                    withContext(NonCancellable) {
                        writeLock.withLock {
                            if (enabled) {
                                merge(source, read, startedAt)
                                lastReads[source.id] = startedAt
                            }
                        }
                    }
                    ChatResult.Ok
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Couldn't refresh ${source.id} chats" }
            ChatResult.Failed
        }
    }

    /** Without [refreshLocks], as it can take a while. */
    private suspend fun recheckOlder(source: ChatSource) = try {
        // What arrives or is sent meanwhile can be missing from it.
        val readAt = clock.now() - RECHECK_MARGIN
        source.recheckOlder()?.let { read ->
            withContext(NonCancellable) { writeLock.withLock { if (enabled) merge(source, read, readAt, readTo = readAt) } }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.e(e) { "Couldn't recheck ${source.id} chats" }
    }

    private suspend fun merge(
        source: ChatSource,
        read: ChatRead.Success,
        readAt: Instant,
        readTo: Instant = Instant.DISTANT_FUTURE,
    ) {
        val readIds = read.chats.mapNotNull { sourceChat ->
            val chat = saveChat(source, sourceChat) ?: return@mapNotNull null
            mergeMessages(source, chat, sourceChat.messages, sourceChat.complete, readAt, readTo)
            chat.id
        }.toSet()
        threadDao.getActiveSince(source.id, read.completeSince.toEpochMilliseconds()).filter { it.id !in readIds }
            .forEach { deleteGone(it, read.completeSince, readAt, readTo) }
        read.allKeys?.let { keys ->
            threadDao.getWithMessages().filter { it.sourceId == source.id && it.sourceKey !in keys }
                .forEach { deleteGone(it, Instant.DISTANT_PAST, readAt, readTo) }
        }
        linkFavourites()
        updateWindow()
    }

    /** Deletes what a read at [readAt] of everything between [readFrom] and [readTo] would have found, and the chat if that's all of it. */
    private suspend fun deleteGone(chat: ChatThread, readFrom: Instant, readAt: Instant, readTo: Instant) {
        val stored = messageDao.getForChat(chat.id)
        val gone = stored.filter { it.isGone(emptySet(), readFrom, readAt, readTo) }
        if (gone.size == stored.size) threadDao.markForDeletion(chat.id)
        delete(gone)
    }

    private suspend fun mergeMessages(
        source: ChatSource,
        chat: ChatThread,
        newest: List<SourceMessage>,
        complete: Boolean,
        readAt: Instant,
        readTo: Instant = Instant.DISTANT_FUTURE,
    ) {
        val keys = newest.map { it.key }.toSet()
        val stored = messageDao.getForChat(chat.id)
        val readFrom = if (complete) Instant.DISTANT_PAST else newest.minOfOrNull { it.time } ?: return
        if (source.canReadOlder && stored.none { it.sourceKey in keys }) {
            // There can be messages in between. Paging reads the older ones again. Deleted before saving the new ones, or
            // the gap wouldn't be noticed after a crash.
            delete(stored.filter { it.timestamp.instant < readFrom && !it.awaitsCopy(readAt) })
        }
        saveMessages(chat, newest, stored)
        delete(messageDao.getForChat(chat.id).filter { it.isGone(keys, readFrom, readAt, readTo) })
    }

    /** Whether a read at [readAt] of everything between [readFrom] and [readTo], which found [keys], shows this isn't on the phone. */
    private fun ChatMessage.isGone(keys: Set<String>, readFrom: Instant, readAt: Instant, readTo: Instant): Boolean = when (sourceKey) {
        null -> !awaitsCopy(readAt) && timestamp.instant - SEND_MATCH_WINDOW > readFrom
        else -> sourceKey !in keys && timestamp.instant > readFrom && timestamp.instant <= readTo
    }

    /** Sent from a watch so recently that its copy might not have been there at [readAt]. */
    private fun ChatMessage.awaitsCopy(readAt: Instant) =
        sourceKey == null && timestamp.instant + SEND_MATCH_WINDOW >= readAt

    private suspend fun delete(messages: List<ChatMessage>) {
        if (messages.isNotEmpty()) messageDao.markAllForDeletion(messages.map { it.id })
    }

    /** The chat with [key], or else the only one which is with the same person. */
    private fun List<ChatThread>.withKey(source: ChatSource, key: String): ChatThread? =
        firstOrNull { it.sourceId == source.id && it.sourceKey == key }
            ?: singleOrNull { it.sourceId == source.id && !it.isGroup && source.isSamePerson(it.sourceKey, key) }

    /** Null if it can't be shown. */
    private suspend fun saveChat(source: ChatSource, sourceChat: SourceChat): ChatThread? {
        val existing = if (sourceChat.isGroup) {
            threadDao.getBySourceKey(source.id, sourceChat.key)
        } else {
            // Under a different number, only one started from a favourite which the phone's copy hasn't been read for yet.
            threadDao.getAll().withKey(source, sourceChat.key)?.takeIf { chat ->
                chat.sourceKey == sourceChat.key || messageDao.getForChat(chat.id).all { it.sourceKey == null }
            }
        }
        val chat = ChatThread(
            id = existing?.id ?: Uuid.random(),
            networkId = sourceChat.network.id,
            sourceId = source.id,
            sourceKey = sourceChat.key,
            addresses = sourceChat.addresses,
            title = sourceChat.title,
            isGroup = sourceChat.isGroup,
            canSend = sourceChat.canSend,
            unread = sourceChat.unread,
            contactId = existing?.contactId,
            avatarHash = sourceChat.avatarHash,
        )
        if (chat.record() == null) {
            logger.w { "Skipping a chat without a title" }
            return null
        }
        val network = sourceChat.network
        if (networkDao.getEntry(network.id) != network) networkDao.save(network)
        if (chat != existing) threadDao.save(chat)
        return chat
    }

    private suspend fun saveMessages(chat: ChatThread, sources: List<SourceMessage>, stored: List<ChatMessage>) {
        val storedByKey = stored.filter { it.sourceKey != null }.associateBy { it.sourceKey }
        // Messages sent from a watch which haven't been found on the network yet.
        val sends = (stored + pendingSends.filter { it.chatId == chat.id })
            .distinctBy { it.id }
            .filter { it.sourceKey == null }
            .sortedBy { it.timestamp.instant }
            .toMutableList()
        val changed = sources.sortedBy { it.time }.mapNotNull { source ->
            val existing = storedByKey[source.key]
            val send = if (existing == null) sends.firstOrNull { it.matches(source) }?.also(sends::remove) else null
            val message = ChatMessage(
                id = existing?.id ?: send?.id ?: Uuid.random(),
                chatId = chat.id,
                sourceKey = source.key,
                timestamp = source.time.asMillisecond(),
                outgoing = source.outgoing,
                body = source.body,
                sender = source.sender.takeIf { chat.isGroup && !source.outgoing },
                photos = source.photos,
            )
            message.takeIf { it != existing && it.record() != null }
        }
        messageDao.saveAll(changed)
    }

    private fun ChatMessage.matches(source: SourceMessage) = source.outgoing && source.body.trim() == body.trim() &&
        (source.time - timestamp.instant).absoluteValue <= SEND_MATCH_WINDOW

    private suspend fun updateWindow() {
        messageDao.markAllBeyondForDeletion(MAX_MESSAGES)
        threadDao.updateSync(WATCH_CHATS)
        messageDao.updateSync(WATCH_MESSAGES)
        networkDao.updateSync()
    }

    private suspend fun linkFavourites(contacts: List<ChatContact>? = null) {
        val chats = threadDao.getAll().filter { !it.isGroup }
        val favourites = sources.flatMap { source ->
            (contacts ?: contactDao.getAll()).mapNotNull { contact ->
                source.chatWith(contact.name, contact.number)?.let { chats.withKey(source, it.key) }?.let { it.id to contact.id }
            }
        }.toMap()
        chats.forEach { chat ->
            val contactId = favourites[chat.id]
            if (chat.contactId != contactId) threadDao.save(chat.copy(contactId = contactId))
        }
    }

    /**
     * The newest messages ordered before ([beforeMs], [beforeId]), or null if there's no such chat. Throws if older
     * ones couldn't be read and none are stored.
     */
    suspend fun messagesBefore(chatId: Uuid, beforeMs: Long, beforeId: Uuid, limit: Int): ChatMessagePage? {
        val chat = threadDao.getEntry(chatId) ?: return null
        suspend fun page() = messageDao.getBefore(chatId, beforeMs, beforeId, limit + 1)
        var messages = page()
        var readFailed = false
        val canRead = enabled && source(chat).canReadOlder
        if (canRead && beforeMs == Long.MAX_VALUE && threadDao.isSynced(chatId) == false) {
            // Refreshes don't read chats outside the watch's window.
            readFailed = tryRead { readNewest(chat) } == null
            if (threadDao.getEntry(chatId) == null) return null
            messages = page()
            check(!readFailed || messages.isNotEmpty()) { "Couldn't read messages" }
        } else if (messages.size <= limit) {
            val stored = messageDao.getForChat(chatId)
            val room = MAX_MESSAGES - stored.size
            if (room > 0 && canRead) {
                val oldest = stored.oldest()
                // Those at that exact time are read again.
                val repeated = stored.count { it.timestamp == oldest?.timestamp }
                val older = tryRead { source(chat).readOlderMessages(chat, oldest, room + repeated) }
                readFailed = older == null || !saveOlder(chat, older, oldest)
                if (threadDao.getEntry(chatId) == null) return null
                messages = page()
                check(!readFailed || messages.isNotEmpty()) { "Couldn't read older messages" }
            }
        }
        return ChatMessagePage(messages.take(limit), hasMore = messages.size > limit || readFailed)
    }

    private suspend fun readNewest(chat: ChatThread) = refreshLocks.getValue(chat.sourceId).withLock {
        val readAt = clock.now()
        val newest = source(chat).readOlderMessages(chat, null, MAX_MESSAGES)
        withContext(NonCancellable) {
            writeLock.withLock {
                if (enabled && threadDao.getEntry(chat.id) != null) {
                    mergeMessages(source(chat), chat, newest, complete = newest.size < MAX_MESSAGES, readAt)
                    updateWindow()
                }
            }
        }
    }

    private fun source(chat: ChatThread): ChatSource = sources.first { it.id == chat.sourceId }

    private fun List<ChatMessage>.oldest() = minWithOrNull(compareBy({ it.timestamp.instant }, { it.id.toString() }))

    /** Null if it failed, or takes longer than the watch waits. */
    private suspend fun <T : Any> tryRead(read: suspend () -> T): T? = try {
        withTimeoutOrNull(READ_TIMEOUT) { read() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.e(e) { "Read failed" }
        null
    }

    /** False if a refresh has since deleted the chat, or the message these continue from. */
    private suspend fun saveOlder(chat: ChatThread, older: List<SourceMessage>, oldest: ChatMessage?) =
        withContext(NonCancellable) {
            writeLock.withLock {
                val stored = messageDao.getForChat(chat.id)
                if (!enabled || threadDao.getEntry(chat.id) == null || stored.oldest()?.id != oldest?.id) return@withLock false
                if (older.isNotEmpty()) {
                    saveMessages(chat, older, stored)
                    updateWindow()
                }
                true
            }
        }

    suspend fun message(id: Uuid): ChatMessage? = messageDao.getEntry(id)

    /** Image files, none if it has no picture. */
    suspend fun avatar(chatId: Uuid): List<ByteArray> =
        threadDao.getEntry(chatId)?.let { source(it).avatar(it) }.orEmpty()

    /** The image file of the [index]th photo the watch was told about. */
    suspend fun photo(messageId: Uuid, index: Int): ByteArray? {
        val message = message(messageId) ?: return null
        val photo = message.watchPhotos.getOrNull(index) ?: return null
        return threadDao.getEntry(message.chatId)?.let { source(it).photo(it, photo) }
    }

    /** Chats whose title contains [query], then what the sources find. Throws if one failed and there are no results. */
    suspend fun search(query: String): List<ChatThread> = coroutineScope {
        val wanted = query.trim().ifEmpty { return@coroutineScope emptyList() }
        val chats = threadDao.getWithMessages().filter { it.title.contains(wanted, ignoreCase = true) }.take(MAX_SEARCH_RESULTS)
        if (chats.size == MAX_SEARCH_RESULTS) return@coroutineScope chats
        val found = sources.map { source -> async { source to tryRead { source.searchChats(wanted, MAX_SEARCH_RESULTS) } } }.awaitAll()
        // Saved so that a message can be sent to the chat's UUID.
        val foundChats = writeLock.withLock {
            found.flatMap { (source, sourceChats) ->
                sourceChats.orEmpty().mapNotNull {
                    val stored = threadDao.getBySourceKey(source.id, it.key) ?: return@mapNotNull saveChat(source, it)
                    val renamed = stored.copy(title = it.title)
                    if (renamed == stored || renamed.record() == null) stored else renamed.also { chat -> threadDao.save(chat) }
                }
            }.also { linkFavourites() }.mapNotNull { threadDao.getEntry(it.id) }
        }
        val results = (chats + foundChats).associateBy { it.id }.values.take(MAX_SEARCH_RESULTS)
        check(results.isNotEmpty() || found.none { (_, sourceChats) -> sourceChats == null }) { "Couldn't search" }
        results
    }

    /** For a notification from [sourceId]'s app. Null if there's no history to open. */
    suspend fun chatLink(sourceId: String, sender: String?, isGroup: Boolean): ChatLink? {
        if (!enabled) return null
        val chats = threadDao.getWithMessages().filter { it.sourceId == sourceId }.ifEmpty { return null }
        return ChatLink(if (isGroup) null else chats.singleOrNull { !it.isGroup && it.title == sender }?.id)
    }

    /**
     * The chat with the message that a notification was about, if that's certain. [text] can be cut short. For an iOS
     * group, [subtitle] is its name and [title] the sender's.
     */
    suspend fun findChat(time: Instant, title: String, subtitle: String, text: String): ChatThread? {
        withTimeoutOrNull(FIND_READ_TIMEOUT) { refresh(force = true) }
        val received = threadDao.getWithMessages().associateWith { chat ->
            messageDao.getForChat(chat.id)
                .filter { !it.outgoing && (it.timestamp.instant - time).absoluteValue <= NOTIFICATION_MATCH_WINDOW }
                .map { MessagesReplyMatcher.normalised(it.body) }
        }.filterValues { it.isNotEmpty() }
        val wanted = MessagesReplyMatcher.normalised(text)
        val matches = if (wanted.isEmpty()) emptySet() else {
            received.filterValues { wanted in it }
                .ifEmpty { received.filterValues { bodies -> bodies.any { it.startsWith(wanted.removeSuffix("…")) } } }.keys
        }
        // Several chats got the same text, or it describes a photo.
        return matches.singleOrNull() ?: matches.ifEmpty { received.keys }.singleOrNull {
            if (subtitle.isEmpty()) !it.isGroup && it.title == title else it.isGroup && it.title == subtitle
        }
    }

    /** Carries on if the watch disconnects, so that a message which was sent is always stored. */
    suspend fun sendToChat(messageId: Uuid, chatId: Uuid, text: String): ChatResult = scope.async {
        val chat = threadDao.getEntry(chatId) ?: return@async ChatResult.NotFound
        send(messageId, chat, text)
    }.await()

    /** As [sendToChat], to a favourite, who might not have a chat yet. */
    suspend fun sendToFavourite(messageId: Uuid, contactId: Uuid, text: String): ChatResult = scope.async {
        val contact = contactDao.getEntry(contactId) ?: return@async ChatResult.NotFound
        val (source, sourceChat) = sources.firstNotNullOfOrNull { source ->
            source.chatWith(contact.name.ifBlank { contact.number }, contact.number)?.let { source to it }
        } ?: return@async ChatResult.Unsupported
        val chat = writeLock.withLock {
            threadDao.getAll().withKey(source, sourceChat.key)
                ?: saveChat(source, sourceChat)?.copy(contactId = contact.id)?.also { threadDao.save(it) }
        } ?: return@async ChatResult.Failed
        send(messageId, chat, text)
    }.await()

    private suspend fun send(messageId: Uuid, chat: ChatThread, text: String): ChatResult {
        val source = source(chat)
        source.availability.value.problem()?.let { return it }
        if (!chat.canSend) return ChatResult.Unsupported
        if (text.isBlank()) return ChatResult.Failed
        val message = ChatMessage(
            id = messageId,
            chatId = chat.id,
            sourceKey = null,
            timestamp = clock.now().asMillisecond(),
            outgoing = true,
            body = text,
            sender = null,
            photos = emptyList(),
        )
        val newest = messageDao.getForChat(chat.id).filter { it.sourceKey != null }.maxByOrNull { it.timestamp.instant }
        writeLock.withLock { pendingSends += message }
        val sent = try {
            source.send(chat, newest, text)
        } catch (e: Exception) {
            logger.e(e) { "Send failed" }
            false
        }
        analytics.incrementHeartbeatCounter("chat.send.history.${if (sent) "success" else "failed"}")
        writeLock.withLock {
            pendingSends -= message
            // Already there if a read found it first.
            if (sent && enabled && messageDao.getEntry(messageId) == null) {
                // A read during the send can have deleted the chat.
                if (threadDao.getEntry(chat.id) == null) threadDao.save(chat)
                messageDao.save(message)
                updateWindow()
            }
        }
        return if (sent) ChatResult.Ok else ChatResult.Failed
    }

    companion object {
        /** What each watch holds. */
        const val WATCH_CHATS = 20
        const val WATCH_MESSAGES = 10

        /** Per chat, on the phone. */
        const val MAX_MESSAGES = 200
        const val MAX_SEARCH_RESULTS = 20
        private val SEND_MATCH_WINDOW = 2.minutes
        private val NOTIFICATION_MATCH_WINDOW = 2.minutes
        private val RECHECK_MARGIN = 1.minutes

        /** The watch gives up after 10 seconds. */
        private val READ_TIMEOUT = 8.seconds

        /** The watch gives up after 40 seconds. */
        private val FIND_READ_TIMEOUT = 35.seconds
    }
}
