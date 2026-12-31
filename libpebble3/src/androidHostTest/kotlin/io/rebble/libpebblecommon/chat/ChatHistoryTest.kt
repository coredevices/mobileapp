package io.rebble.libpebblecommon.chat

import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleConfigFlow
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.PacketPriority
import io.rebble.libpebblecommon.RealLibPebbleAnalytics
import io.rebble.libpebblecommon.WatchConfig
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.connection.PebbleProtocolHandler
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.inMemoryDatabase
import io.rebble.libpebblecommon.database.dao.BlobDbDao
import io.rebble.libpebblecommon.database.dao.BlobDbRecord
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.database.entity.ChatContact
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatNetwork
import io.rebble.libpebblecommon.database.entity.ChatPhoto
import io.rebble.libpebblecommon.database.entity.ChatRepliesEntry
import io.rebble.libpebblecommon.database.entity.ChatThread
import io.rebble.libpebblecommon.database.entity.MuteState
import io.rebble.libpebblecommon.database.entity.NotificationAppBlobItem
import io.rebble.libpebblecommon.database.entity.NotificationAppItem
import io.rebble.libpebblecommon.di.ConnectionCoroutineScope
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import io.rebble.libpebblecommon.metadata.WatchType
import io.rebble.libpebblecommon.packets.ChatHistoryPacket
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.protocolhelpers.PebblePacket
import io.rebble.libpebblecommon.services.ChatHistoryService
import io.rebble.libpebblecommon.services.FirmwareVersion
import io.rebble.libpebblecommon.util.DataBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val WATCH = "watch"
private val NOW = Instant.fromEpochSeconds(1_800_000_000)
private val LAST_UUID = Uuid.parse("ffffffff-ffff-ffff-ffff-ffffffffffff")

private val SMS = ChatNetwork(1, "SMS", ChatNetwork.ICON_SMS)

private class FakeSource(override val id: String, val ownsFavourites: Boolean) : ChatSource {
    override val availability = MutableStateFlow(ChatAvailability.Ready)
    override val changes = MutableSharedFlow<Unit>()
    var read: ChatRead = ChatRead.Success(emptyList(), Instant.DISTANT_PAST)
    var older = emptyList<SourceMessage>()
    var searchResults = emptyList<SourceChat>()
    var onSend: suspend () -> Boolean = { true }
    var onRead: suspend () -> Unit = {}
    var onReadOlder: suspend () -> Unit = {}
    var onSearch: suspend () -> Unit = {}
    var reads = 0
    val sentTo = mutableListOf<String>()
    var sentAfter: String? = null
    var olderCheck: suspend () -> ChatRead.Success? = { null }
    override suspend fun recheckOlder() = olderCheck()
    var clears = 0
    override fun cleared() { clears++ }
    override fun isSamePerson(key: String, other: String) = other == "+44$key" || key == "+44$other"
    override var canReadOlder = true
    override var cooldown = Duration.ZERO
    val notifications = mutableListOf<String>()
    override fun notificationPosted(appId: String) {
        notifications += appId
    }

    override suspend fun readChats(chatLimit: Int, messageLimit: Int): ChatRead {
        reads++
        return read.also { onRead() }
    }
    override suspend fun readOlderMessages(chat: ChatThread, oldest: ChatMessage?, limit: Int): List<SourceMessage> {
        onReadOlder()
        return older.filter { oldest == null || it.time <= oldest.timestamp.instant }.sortedByDescending { it.time }.take(limit)
    }
    override suspend fun searchChats(query: String, limit: Int) = searchResults.also { onSearch() }
    override suspend fun send(chat: ChatThread, newest: ChatMessage?, text: String): Boolean {
        sentTo += chat.sourceKey
        sentAfter = newest?.sourceKey
        return onSend()
    }
    override suspend fun avatar(chat: ChatThread) = listOf(chat.sourceKey.encodeToByteArray())
    override suspend fun photo(chat: ChatThread, photo: ChatPhoto) = photo.source.encodeToByteArray()
    override fun chatWith(name: String, number: String) =
        if (ownsFavourites) SourceChat(addressKey(number), SMS, name, isGroup = false, canSend = true) else null
}

private class FakeWatch : PebbleProtocolHandler {
    override val inboundMessages = MutableSharedFlow<PebblePacket>()
    override val rawInboundMessages: Flow<ByteArray> = emptyFlow()
    val replies = Channel<ChatHistoryPacket>(Channel.UNLIMITED)

    override suspend fun send(message: PebblePacket, priority: PacketPriority) {
        replies.send(message as ChatHistoryPacket)
    }
    override suspend fun send(message: ByteArray, priority: PacketPriority) = error("Not used")

    /** The next reply's request id, and its result code. */
    suspend fun nextResult() = withTimeout(5.seconds) { replies.receive() }.let { it.requestId.get().toInt() to it.body.get()[0].toInt() }
}

/** Runs against a real SQLite database. */
class ChatHistoryTest {
    private val db = inMemoryDatabase()
    private val sms = FakeSource("sms", ownsFavourites = true)
    private val beeper = FakeSource("beeper", ownsFavourites = false)
    private var now = NOW
    private val config = MutableStateFlow(LibPebbleConfig())
    private val job = Job()
    private val threads = db.chatThreadDao()
    private val messages = db.chatMessageDao()
    private val networks = db.chatNetworkDao()
    private val history = ChatHistory(
        networks, threads, messages, db.chatContactDao(), listOf(sms, beeper),
        LibPebbleCoroutineScope(Dispatchers.Default + job), RealLibPebbleAnalytics(),
        object : Clock { override fun now() = now },
        WatchConfigFlow(config),
    )

    @After
    fun close() {
        runBlocking { job.cancelAndJoin() }
        db.close()
    }

    private fun message(key: String, seconds: Int, body: String = key, outgoing: Boolean = false) =
        SourceMessage(key, NOW + seconds.seconds, outgoing, body)

    private fun chat(number: String, vararg messages: SourceMessage) =
        SourceChat(addressKey(number), SMS, title = "Name $number", isGroup = false, canSend = true, messages = messages.toList())

    private suspend fun refresh(vararg chats: SourceChat, since: Instant = Instant.DISTANT_PAST) {
        sms.read = ChatRead.Success(chats.toList(), since)
        assertEquals(ChatResult.Ok, history.refresh())
    }

    private suspend fun thread(number: String) = assertNotNull(threads.getBySourceKey("sms", number))

    /** Does what BlobDB does for a watch. Returns how many records it (wrote, deleted). */
    private suspend fun <T : BlobDbRecord> BlobDbDao<T>.syncToWatch(): Pair<Int, Int> {
        val inserts = dirtyRecordsForWatchInsert(WATCH, 0, 0).first()
        inserts.forEach { markSyncedToWatch(WATCH, it, it.recordHashcode) }
        val deletes = dirtyRecordsForWatchDelete(WATCH, 0).first()
        deletes.forEach { markDeletedFromWatch(WATCH, it, it.recordHashcode) }
        return inserts.size to deletes.size
    }

    private suspend fun page(chat: ChatThread, before: ChatMessage? = null, limit: Int = 10) = assertNotNull(
        history.messagesBefore(
            chat.id, before?.timestamp?.instant?.toEpochMilliseconds() ?: Long.MAX_VALUE, before?.id ?: Uuid.NIL, limit,
        )
    )

    @Test
    fun windowIsTheNewestMessagesOfTheNewestChats() = runBlocking {
        val chats = (1..21).map { c ->
            chat("$c", *(1..11).map { message("$c-$it", c * 100 + it) }.toTypedArray())
        }
        refresh(*chats.toTypedArray())
        assertEquals(20 to 0, threads.syncToWatch())
        assertEquals(200 to 0, messages.syncToWatch())
        assertEquals(1 to 0, networks.syncToWatch())
        assertEquals(false, threads.isSynced(thread("1").id))
        assertEquals(11, messages.getForChat(thread("1").id).size)
    }

    @Test
    fun onlyChangesAreWritten() = runBlocking {
        val first = (1..10).map { message("$it", it) }
        refresh(chat("1", *first.toTypedArray()))
        threads.syncToWatch()
        messages.syncToWatch()

        refresh(chat("1", *first.toTypedArray()))
        assertEquals(0 to 0, threads.syncToWatch())
        assertEquals(0 to 0, messages.syncToWatch())

        val next = (first.drop(1) + message("11", 11)).toTypedArray()
        refresh(chat("1", *next).copy(unread = 1))
        assertEquals(1 to 0, threads.syncToWatch())
        assertEquals(1 to 1, messages.syncToWatch())
    }

    @Test
    fun aChatPushedOutOfTheWindowLeavesTheWatchButNotThePhone() = runBlocking {
        val chats = (1..20).map { chat("$it", message("m$it", it)) }
        refresh(*chats.toTypedArray())
        threads.syncToWatch()
        messages.syncToWatch()
        val since = NOW + 1.seconds
        refresh(*(chats.drop(1) + chat("21", message("m21", 21))).toTypedArray(), since = since)
        assertEquals(1 to 1, threads.syncToWatch())
        assertEquals(1 to 1, messages.syncToWatch())
        assertEquals(1, messages.getForChat(thread("1").id).size)
    }

    @Test
    fun whatWasDeletedOnThePhoneIsDeleted() = runBlocking {
        refresh(chat("1", message("a", 1), message("b", 2), message("c", 3)), chat("2", message("d", 4)))
        assertEquals(1 to 0, networks.syncToWatch())
        refresh(chat("1", message("a", 1), message("c", 3)))
        assertEquals(listOf("a", "c"), messages.getForChat(thread("1").id).map { it.sourceKey }.sortedBy { it })
        assertNull(threads.getBySourceKey("sms", "2"))
        // "a" is older than anything read, so it's unknown whether it still exists.
        refresh(chat("1", message("c", 3)))
        assertEquals(2, messages.getForChat(thread("1").id).size)

        refresh()
        assertEquals(0 to 1, networks.syncToWatch())
    }

    @Test
    fun aChatOutsideTheWindowIsDeletedOnceThePhoneDoesNotHaveIt() = runBlocking {
        val chats = (1..21).map { chat("$it", message("m$it", it)) }
        refresh(*chats.toTypedArray())
        sms.searchResults = listOf(chat("new"))
        history.search("new")
        suspend fun read(allKeys: Set<String>) {
            sms.read = ChatRead.Success(chats.drop(1), NOW + 1.seconds, allKeys)
            assertEquals(ChatResult.Ok, history.refresh())
        }
        read(chats.map { it.key }.toSet())
        assertEquals(listOf("1"), history.search("name 1").map { it.sourceKey }.filter { it == "1" })
        read(chats.drop(1).map { it.key }.toSet())
        assertNull(threads.getBySourceKey("sms", "1"))
        // Found by a search, but not messaged yet.
        assertNotNull(threads.getBySourceKey("sms", "new"))
        assertEquals(21, threads.getAll().size)
    }

    @Test
    fun openingAChatOutsideTheWindowReadsItsNewestMessages() = runBlocking {
        val chats = (1..21).map { chat("$it", message("m$it", it)) }
        refresh(*chats.toTypedArray())
        val old = thread("1")
        assertEquals(false, threads.isSynced(old.id))
        val now = (1..15).map { message("n$it", it - 30) }
        sms.older = now
        val page = page(old)
        assertEquals((15 downTo 6).map { "n$it" }, page.messages.map { it.sourceKey })
        assertTrue(page.hasMore)
        assertEquals((5 downTo 1).map { "n$it" }, page(old, page.messages.last()).messages.map { it.sourceKey })
        assertEquals(now.map { it.key }, keys("1"))

        sms.onReadOlder = { error("No permission") }
        assertEquals(page.messages, page(old).messages)
    }

    private suspend fun keys(number: String) = messages.getForChat(thread(number).id).sortedBy { it.timestamp.instant }.map { it.sourceKey }

    @Test
    fun aCompleteReadDeletesTheOldestMessagesToo() = runBlocking {
        refresh(chat("1", message("a", 1), message("b", 2)))
        refresh(chat("1", message("b", 2)).copy(complete = true))
        assertEquals(listOf<String?>("b"), keys("1"))
        refresh(chat("1").copy(complete = true))
        assertEquals(emptyList(), keys("1"))
    }

    @Test
    fun messagesMissedBetweenReadsAreFoundByPaging() = runBlocking {
        sms.older = (1..40).map { message("$it", it) }
        refresh(chat("1", *sms.older.take(10).toTypedArray()))
        refresh(chat("1", *sms.older.takeLast(10).toTypedArray()))
        val chat = thread("1")
        val seen = mutableListOf<ChatMessage>()
        do {
            val page = page(chat, seen.lastOrNull())
            seen += page.messages
        } while (page.hasMore)
        assertEquals((40 downTo 1).map { "$it" }, seen.map { it.sourceKey })
    }

    @Test
    fun aChatWhoseNewestMessageWasDeletedKeepsTheRest() = runBlocking {
        refresh(chat("1", message("a", 1), message("b", 20)), chat("2", message("c", 10)))
        val id = thread("1").id
        refresh(chat("2", message("c", 10)), since = NOW + 5.seconds)
        assertEquals(id, thread("1").id)
        assertEquals(listOf<String?>("a"), keys("1"))
    }

    @Test
    fun sendersWithLettersAreKeptApart() = runBlocking {
        refresh(chat("BANK24", message("a", 1)), chat("SHOP24", message("b", 2)), chat("(2) 4", message("c", 3)))
        assertEquals(setOf("bank24", "shop24", "24"), threads.getAll().map { it.sourceKey }.toSet())
    }

    @Test
    fun aRefreshFinishesIfTheWatchDisconnects() = runBlocking {
        sms.read = ChatRead.Success(listOf(chat("1", message("a", 1))), Instant.DISTANT_PAST)
        val request = Job()
        sms.onRead = { request.cancel() }
        launch(request) { history.refresh() }.join()
        assertEquals(1 to 0, threads.syncToWatch())
        assertEquals(1 to 0, messages.syncToWatch())
    }

    @Test
    fun aChatDeletedWhilePagingStaysDeleted() = runBlocking {
        sms.older = listOf(message("a", 1))
        refresh(chat("1", message("b", 2)))
        val chat = thread("1")
        sms.onReadOlder = { refresh() }
        assertNull(history.messagesBefore(chat.id, Long.MAX_VALUE, LAST_UUID, 10))
        assertEquals(emptyList(), messages.getForChat(chat.id))
    }

    @Test
    fun olderMessagesAreNotSavedAcrossAGapFoundWhilePaging() = runBlocking {
        sms.older = (1..40).map { message("$it", it) }
        refresh(chat("1", *sms.older.subList(5, 10).toTypedArray()))
        val chat = thread("1")
        sms.onReadOlder = { refresh(chat("1", *sms.older.takeLast(5).toTypedArray())) }
        assertTrue(page(chat).hasMore)
        assertEquals((36..40).map<Int, String?> { "$it" }, keys("1"))
    }

    @Test
    fun storedMessagesAreShownIfOlderOnesCannotBeRead() = runTest {
        refresh(chat("1", message("a", 1), message("b", 2)))
        val chat = thread("1")
        sms.onReadOlder = { error("No permission") }
        val page = page(chat)
        assertEquals(listOf("b", "a"), page.messages.map { it.sourceKey })
        assertTrue(page.hasMore)
        assertFailsWith<IllegalStateException> { page(chat, page.messages.last()) }

        sms.onReadOlder = { awaitCancellation() }
        assertEquals(page, page(chat))
    }

    @Test
    fun aSentMessageWithoutACopyIsDeletedOnceItWouldBeThere() = runBlocking {
        val a = message("a", -600)
        refresh(chat("1", a))
        val id = Uuid.random()
        history.sendToChat(id, thread("1").id, "Hi")
        now = NOW + 1.minutes
        refresh(chat("1", a))
        assertEquals(listOf("a", null), keys("1"))
        now = NOW + 3.minutes
        refresh(chat("1", a))
        assertEquals(listOf<String?>("a"), keys("1"))
    }

    @Test
    fun pagingDoesNotSkipMessagesWithTheSameTime() = runBlocking {
        refresh(chat("1", *(1..9).map { message("$it", 1) }.toTypedArray()))
        val chat = thread("1")
        val seen = mutableListOf<ChatMessage>()
        do {
            val page = page(chat, seen.lastOrNull(), limit = 2)
            seen += page.messages
        } while (page.hasMore)
        assertEquals(9, seen.size)
        assertEquals(9, seen.distinctBy { it.id }.size)
        assertEquals(seen.map { it.id.toString() }.sortedDescending(), seen.map { it.id.toString() })
        assertNull(history.messagesBefore(Uuid.random(), Long.MAX_VALUE, LAST_UUID, 2))
    }

    @Test
    fun olderMessagesAreFetchedUpToTheLimit() = runBlocking {
        sms.older = (1..300).map { message("$it", it) }
        refresh(chat("1", *sms.older.takeLast(10).toTypedArray()))
        val chat = thread("1")
        val seen = mutableListOf<ChatMessage>()
        do {
            val page = page(chat, seen.lastOrNull(), limit = 50)
            seen += page.messages
        } while (page.hasMore)
        assertEquals((300 downTo 101).map { "$it" }, seen.map { it.sourceKey })
        // The window is still the newest ones.
        assertEquals(10 to 0, messages.syncToWatch())
    }

    @Test
    fun aSentMessageKeepsItsIdWhenItsCopyIsRead() = runBlocking {
        refresh(chat("1", message("a", -60)))
        val id = Uuid.random()
        assertEquals(ChatResult.Ok, history.sendToChat(id, thread("1").id, "Hi"))
        assertNull(messages.getEntry(id)?.sourceKey)

        // The copy isn't there yet.
        refresh(chat("1", message("a", -60)))
        assertNotNull(messages.getEntry(id))

        refresh(chat("1", message("a", -60), message("sent", 5, "Hi", outgoing = true)))
        assertEquals("sent", messages.getEntry(id)?.sourceKey)
        assertEquals(2, messages.getForChat(thread("1").id).size)
    }

    @Test
    fun aCopyReadDuringTheSendIsNotDuplicated() = runBlocking {
        refresh(chat("1", message("a", -60)))
        val id = Uuid.random()
        val sending = CompletableDeferred<Unit>()
        sms.onSend = {
            refresh(chat("1", message("a", -60), message("sent", 1, "Hi", outgoing = true)))
            sending.complete(Unit)
            true
        }
        assertEquals(ChatResult.Ok, history.sendToChat(id, thread("1").id, "Hi"))
        assertTrue(sending.isCompleted)
        assertEquals("sent", messages.getEntry(id)?.sourceKey)
        assertEquals(2, messages.getForChat(thread("1").id).size)
    }

    @Test
    fun theSameTextSentTwiceIsTwoMessages() = runBlocking {
        refresh(chat("1", message("a", -60)))
        val ids = List(2) { Uuid.random() }
        ids.forEach { history.sendToChat(it, thread("1").id, "Hi") }
        refresh(chat("1", message("a", -60), message("s1", 1, "Hi", true), message("s2", 2, "Hi", true)))
        assertEquals(setOf("s1", "s2"), ids.map { messages.getEntry(it)?.sourceKey }.toSet())
        assertEquals(3, messages.getForChat(thread("1").id).size)
    }

    @Test
    fun failedSendsStoreNothing() = runBlocking {
        refresh(chat("1", message("a", 1)))
        val chat = thread("1")
        sms.onSend = { false }
        assertEquals(ChatResult.Failed, history.sendToChat(Uuid.random(), chat.id, "Hi"))
        assertEquals(1, messages.getForChat(chat.id).size)
        assertEquals(ChatResult.NotFound, history.sendToChat(Uuid.random(), Uuid.random(), "Hi"))
        sms.availability.value = ChatAvailability.NeedsPermission
        assertEquals(ChatResult.NeedsPermission, history.sendToChat(Uuid.random(), chat.id, "Hi"))
        sms.availability.value = ChatAvailability.Ready
        threads.save(chat.copy(canSend = false))
        assertEquals(ChatResult.Unsupported, history.sendToChat(Uuid.random(), chat.id, "Hi"))
        assertEquals(1, sms.sentTo.size)
    }

    @Test
    fun sendingToAFavouriteStartsOrFindsTheirChat() = runBlocking {
        val contact = ChatContact(Uuid.random(), "Al", "+1 (23)", 0)
        db.chatContactDao().insertOrReplace(contact)
        history.sendToFavourite(Uuid.random(), contact.id, "Hi")
        val chat = thread("+123")
        assertEquals("Al", chat.title)
        assertEquals(contact.id, chat.contactId)
        assertEquals(true, threads.isSynced(chat.id))

        refresh(chat("+123", message("s", 1, "Hi", outgoing = true)))
        assertEquals(chat.id, thread("+123").id)
        assertEquals(contact.id, thread("+123").contactId)
        history.sendToFavourite(Uuid.random(), contact.id, "Again")
        assertEquals(1, threads.getAll().size)
        assertEquals(2, messages.getForChat(chat.id).size)
    }

    @Test
    fun aFailedFirstSendToAFavouriteDoesNotReachTheWatch() = runBlocking {
        val contact = ChatContact(Uuid.random(), "Al", "1", 0)
        db.chatContactDao().insertOrReplace(contact)
        sms.onSend = { false }
        assertEquals(ChatResult.Failed, history.sendToFavourite(Uuid.random(), contact.id, "Hi"))
        val chat = thread("1")
        assertEquals(0 to 0, threads.syncToWatch())
        assertEquals(emptyList(), messages.getForChat(chat.id))

        // The copy is read before the send returns.
        val id = Uuid.random()
        sms.onSend = {
            refresh(chat("1", message("s", 1, "Hi", outgoing = true)))
            true
        }
        assertEquals(ChatResult.Ok, history.sendToFavourite(id, contact.id, "Hi"))
        assertEquals(chat.id, thread("1").id)
        assertEquals(listOf(id), messages.getForChat(chat.id).map { it.id })
        assertEquals(1 to 0, threads.syncToWatch())
    }

    @Test
    fun aMessageSentWhileItsChatIsDeletedIsKept() = runBlocking {
        refresh(chat("1", message("a", 1)))
        val chat = thread("1")
        sms.onSend = {
            refresh()
            true
        }
        val id = Uuid.random()
        assertEquals(ChatResult.Ok, history.sendToChat(id, chat.id, "Hi"))
        assertEquals(chat.id, thread("1").id)
        assertEquals(listOf(id), messages.getForChat(chat.id).map { it.id })
    }

    @Test
    fun searchFindsChatsThenPeople() = runBlocking {
        refresh(chat("1", message("a", 1)), chat("2", message("b", 2)))
        sms.searchResults = listOf(chat("1").copy(title = "Other"), chat("3"))
        val found = history.search(" name ")
        assertEquals(listOf("2", "1", "3"), found.map { it.sourceKey })
        assertEquals("Other", found[1].title)
        assertEquals("Other", thread("1").title)
        assertFalse(threads.isSynced(found.last().id)!!)

        assertEquals(ChatResult.Ok, history.sendToChat(Uuid.random(), found.last().id, "Hi"))
        assertEquals(true, threads.isSynced(found.last().id))
    }

    @Test
    fun imagesAreFoundByTheIdsTheWatchHas() = runBlocking {
        // The watch isn't told about the first photo, which has no size.
        val photos = listOf(ChatPhoto("a", 0, 0), ChatPhoto("b", 4, 3), ChatPhoto("c", 4, 3))
        refresh(chat("1", message("m", 1).copy(photos = photos)))
        val chat = thread("1")
        val message = messages.getForChat(chat.id).single()
        assertEquals(listOf("b", "c", null), (0..2).map { history.photo(message.id, it)?.decodeToString() })
        assertNull(history.photo(chat.id, 0))
        assertEquals("1", history.avatar(chat.id).single().decodeToString())
        assertTrue(history.avatar(message.id).isEmpty())

        refresh()
        assertNull(history.photo(message.id, 0))
        assertTrue(history.avatar(chat.id).isEmpty())
    }

    @Test
    fun aSlowSendDoesNotHoldUpOtherRequests() = runBlocking {
        refresh(chat("1", message("a", 1)))
        val watch = FakeWatch()
        ChatHistoryService(watch, ConnectionCoroutineScope(Dispatchers.Default + job), history).apply {
            init()
            handleRequests()
        }
        watch.inboundMessages.subscriptionCount.first { it == 1 }
        val radio = CompletableDeferred<Boolean>()
        sms.onSend = { radio.await() }

        val text = "Hi".encodeToByteArray().asUByteArray()
        val send = Uuid.random().toUByteArray() + ubyteArrayOf(0u) + thread("1").id.toUByteArray() +
            ubyteArrayOf(1u, 3u, 2u, 0u) + text
        watch.inboundMessages.emit(ChatHistoryPacket(ChatHistoryPacket.COMMAND_SEND, 1u, send))
        watch.inboundMessages.emit(ChatHistoryPacket(ChatHistoryPacket.COMMAND_APP_OPENED, 2u, ubyteArrayOf(0u)))
        assertEquals(2 to 0, watch.nextResult())
        // Malformed, then unknown.
        watch.inboundMessages.emit(ChatHistoryPacket(ChatHistoryPacket.COMMAND_GET_MESSAGES, 3u, ubyteArrayOf(0u)))
        assertEquals(3 to 3, watch.nextResult())
        watch.inboundMessages.emit(ChatHistoryPacket(8u, 4u, ubyteArrayOf(0u)))
        assertEquals(4 to 1, watch.nextResult())
        radio.complete(true)
        assertEquals(1 to 0, watch.nextResult())
    }

    @Test
    fun requestsDuringNegotiationAreAnsweredAfterIt() = runBlocking {
        val watch = FakeWatch()
        val service = ChatHistoryService(watch, ConnectionCoroutineScope(Dispatchers.Default + job), history)
        service.init()
        watch.inboundMessages.subscriptionCount.first { it == 1 }
        watch.inboundMessages.emit(ChatHistoryPacket(ChatHistoryPacket.COMMAND_APP_OPENED, 1u, ubyteArrayOf(0u)))
        delay(100.milliseconds)
        assertEquals(0, sms.reads)
        assertTrue(watch.replies.isEmpty)
        service.handleRequests()
        assertEquals(1 to 0, watch.nextResult())
        assertEquals(1, sms.reads)
    }

    @Test
    fun losingPermissionClearsOnlyThatSource() = runBlocking {
        beeper.read = ChatRead.Success(listOf(chat("1", message("w", 1)).copy(network = whatsApp)), Instant.DISTANT_PAST)
        refresh(chat("1", message("a", 1).copy(sender = "Al")).copy(isGroup = true, addresses = listOf("1")))
        threads.syncToWatch()
        messages.syncToWatch()
        sms.read = ChatRead.Failed(ChatResult.NeedsPermission)
        history.refresh()
        assertEquals(listOf("beeper"), threads.getAll().map { it.sourceId })
        // Still there for the watch to be told to delete them, but blank.
        val chat = threads.dirtyRecordsForWatchDelete(WATCH, 0).first().single().record
        assertEquals(listOf("", "", emptyList<String>()), listOf(chat.title, chat.sourceKey, chat.addresses))
        val message = messages.dirtyRecordsForWatchDelete(WATCH, 0).first().single().record
        assertEquals(listOf("", null), listOf(message.body, message.sender))
        assertEquals(0 to 1, threads.syncToWatch())
        assertEquals(0 to 1, messages.syncToWatch())
    }

    @Test
    fun aNotificationLinksToAKnownPersonsChat() = runBlocking {
        assertNull(history.chatLink("sms", "Name 1", isGroup = false))
        refresh(chat("1", message("a", 1)), chat("2", message("b", 2)).copy(title = "Name 1", isGroup = true))
        val reads = sms.reads
        assertEquals(ChatLink(thread("1").id), history.chatLink("sms", "Name 1", isGroup = false))
        assertEquals(ChatLink(null), history.chatLink("sms", "Name 1", isGroup = true))
        assertEquals(ChatLink(null), history.chatLink("sms", "New", isGroup = false))
        assertNull(history.chatLink("other", "Name 1", isGroup = false))
        assertEquals(reads, sms.reads)
        setEnabled(false)
        assertNull(history.chatLink("sms", "Name 1", isGroup = false))
    }

    private suspend fun find(title: String, text: String, subtitle: String = "") =
        history.findChat(NOW + 603.seconds, title, subtitle, text)?.sourceKey

    @Test
    fun aNotificationsChatIsFoundByItsMessage() = runBlocking {
        refresh(chat("1", message("a", 1)))
        // Not read before. The same text was sent to it, and received elsewhere long before.
        val long = "a".repeat(600)
        val group = chat("g", message("b", 600, "Hi "), message("c", 590, "Yes", outgoing = true), message("e", 595, long))
            .copy(isGroup = true)
        sms.read = ChatRead.Success(listOf(chat("1", message("a", 1, "Hi")), group), Instant.DISTANT_PAST)
        assertEquals("g", find("Family: Al", "Hi"))
        assertEquals("g", find("Family: Al", long.take(480)))
        assertEquals("g", find("Family: Al", long.take(500) + "…"))
        assertNull(find("Family: Al", "Yes"))
        assertNull(find("Family: Al", "Other"))
        assertNull(find("Family: Al", ""))
    }

    @Test
    fun aNotificationsChatIsFoundByNameIfItsMessageIsNotEnough() = runBlocking {
        refresh(chat("1", message("a", 601, "Hi")), chat("2", message("b", 602, "Hi")), chat("3", message("c", 1)))
        assertEquals("2", find("Name 2", "Hi"))
        assertNull(find("Other", "Hi"))
        assertEquals("1", find("Name 1", "Picture"))
        assertNull(find("Name 3", "Picture"))
    }

    @Test
    fun anIosGroupNotificationIsNotMatchedToItsSendersChat() = runBlocking {
        val family = chat("g", message("b", 602, "Hi")).copy(title = "Family", isGroup = true)
        refresh(chat("1", message("a", 601, "Hi")), family)
        assertEquals("g", find("Name 1", "Hi", subtitle = "Family"))
        assertEquals("1", find("Name 1", "Hi"))
        assertNull(find("Name 1", "Hi", subtitle = "Friends"))
    }

    @Test
    fun olderMessagesAreKeptIfTheyCannotBeReadAgain() = runBlocking {
        sms.canReadOlder = false
        sms.older = listOf(message("z", 0))
        refresh(chat("1", message("a", 1), message("b", 2)))
        val newer = ChatRead.Success(listOf(chat("1", message("c", 9))), NOW + 8.seconds)
        sms.read = newer
        assertEquals(ChatResult.Ok, history.refresh())
        assertEquals(listOf("c", "b", "a"), page(thread("1")).messages.map { it.sourceKey })
        // Outside the watch's window too.
        val others = (1..20).map { chat("other$it", message("m$it", 100 + it)) }
        sms.read = ChatRead.Success(others, NOW + 100.seconds)
        history.refresh()
        assertEquals(false, threads.isSynced(thread("1").id))
        val page = page(thread("1"))
        assertEquals(listOf("c", "b", "a"), page.messages.map { it.sourceKey })
        assertFalse(page.hasMore)
    }

    @Test
    fun openingTheAppAgainDoesNotReadWithinTheCooldown() = runBlocking {
        sms.cooldown = 10.seconds
        history.refresh()
        now += 5.seconds
        assertEquals(ChatResult.Ok, history.refresh())
        assertEquals(1, sms.reads)
        history.findChat(now, "Al", "", "Hi")
        assertEquals(2, sms.reads)
        now += 11.seconds
        history.refresh()
        assertEquals(3, sms.reads)
        sms.read = ChatRead.Failed(ChatResult.Failed)
        beeper.read = ChatRead.Failed(ChatResult.Failed)
        now += 11.seconds
        repeat(2) { assertEquals(ChatResult.Failed, history.refresh()) }
        assertEquals(5, sms.reads)
    }

    @Test
    fun aSendGetsTheNewestMessageFromTheSource() = runBlocking {
        refresh(chat("1", message("a", 1), message("b", 2)))
        history.sendToChat(Uuid.random(), thread("1").id, "Hi")
        assertEquals("b", sms.sentAfter)
    }

    @Test
    fun aNotificationIsPassedOnWithoutAReply() = runBlocking {
        val watch = FakeWatch()
        ChatHistoryService(watch, ConnectionCoroutineScope(Dispatchers.Default + job), history).apply {
            init()
            handleRequests()
        }
        watch.inboundMessages.subscriptionCount.first { it == 1 }
        val app = "com.apple.MobileSMS".encodeToByteArray().asUByteArray()
        watch.inboundMessages.emit(
            ChatHistoryPacket(ChatHistoryPacket.COMMAND_NOTIFICATION_POSTED, 0u, ubyteArrayOf(1u, 32u, app.size.toUByte(), 0u) + app)
        )
        watch.inboundMessages.emit(ChatHistoryPacket(ChatHistoryPacket.COMMAND_APP_OPENED, 1u, ubyteArrayOf(0u)))
        assertEquals(1 to 0, watch.nextResult())
        withTimeout(5.seconds) { while (sms.notifications.isEmpty()) delay(10.milliseconds) }
        assertEquals(listOf("com.apple.MobileSMS"), sms.notifications.toList())
    }

    @Test
    fun messagesNotificationsCanOpenTheChatWhileThereIsHistory() = runBlocking {
        val app = NotificationAppItem(
            packageName = ChatRepliesEntry.MESSAGES_APP_ID, name = "Messages", muteState = MuteState.Never,
            channelGroups = emptyList(), stateUpdated = NOW.asMillisecond(), lastNotified = NOW.asMillisecond(),
            vibePatternName = null, colorName = null, iconCode = null,
        )
        fun actions(vararg capabilities: ProtocolCapsFlag, item: NotificationAppItem = app): List<TimelineActionType?> {
            val value = item.value(
                ValueParams(
                    platform = WatchType.EMERY,
                    capabilities = capabilities.toSet(),
                    firmwareVersion = FirmwareVersion("v0.0.0", Instant.DISTANT_PAST, 0, 0, 0, null, "", false, false, false),
                    chatRepliesDao = db.chatRepliesDao(),
                    strings = LibPebbleStringsFlow(MutableStateFlow(LibPebbleStrings())),
                    libPebbleConfigFlow = LibPebbleConfigFlow(config),
                )
            )!!
            return NotificationAppBlobItem().apply { fromBytes(DataBuffer(value)) }.actions.list
                .map { action -> TimelineActionType.entries.first { it.value == action.type.get() } }
        }
        val history = ProtocolCapsFlag.SupportsChatHistory
        assertEquals(emptyList(), actions(history))
        db.chatRepliesDao().insertOrReplace(ChatRepliesEntry(ChatRepliesEntry.KEY, listOf("Ok")))
        assertEquals(listOf<TimelineActionType?>(TimelineActionType.AncsResponse, TimelineActionType.OpenChat), actions(history))
        assertEquals(listOf<TimelineActionType?>(TimelineActionType.AncsResponse), actions())
        assertEquals(emptyList(), actions(history, item = app.copy(packageName = "other")))
        setEnabled(false)
        assertEquals(listOf<TimelineActionType?>(TimelineActionType.AncsResponse), actions(history))
    }

    @Test
    fun theWatchCanAskForANotificationsChat() = runBlocking {
        refresh(chat("1", message("a", 1, "Hi")))
        val watch = FakeWatch()
        ChatHistoryService(watch, ConnectionCoroutineScope(Dispatchers.Default + job), history).apply {
            init()
            handleRequests()
        }
        watch.inboundMessages.subscriptionCount.first { it == 1 }
        val time = NOW.toEpochMilliseconds()
        suspend fun ask(id: UShort, text: String) = watch.inboundMessages.emit(
            ChatHistoryPacket(
                ChatHistoryPacket.COMMAND_FIND_CHAT, id,
                UByteArray(8) { (time shr (8 * it)).toUByte() } + ubyteArrayOf(1u, 3u, 2u, 0u) + text.encodeToByteArray().asUByteArray(),
            )
        )
        ask(1u, "Hi")
        val reply = withTimeout(5.seconds) { watch.replies.receive() }
        assertEquals(ChatHistoryPacket.chats(1u, listOf(thread("1"))).serialize().toList(), reply.serialize().toList())
        ask(2u, "No")
        assertEquals(2 to 2, watch.nextResult())
    }

    private fun setEnabled(enabled: Boolean) {
        config.value = LibPebbleConfig(watchConfig = WatchConfig(syncChatHistory = enabled))
    }

    @Test
    fun turningHistoryOffDeletesItAndKeepsNothingNew() = runBlocking {
        refresh(chat("1", message("a", 1)))
        assertEquals(1 to 0, messages.syncToWatch())
        assertEquals(1 to 0, threads.syncToWatch())
        assertEquals(1 to 0, networks.syncToWatch())
        history.init()
        setEnabled(false)
        withTimeout(5.seconds) { while (threads.getAll().isNotEmpty() || networks.isSynced(SMS.id) != false) delay(10.milliseconds) }
        assertEquals("", messages.dirtyRecordsForWatchDelete(WATCH, 0).first().single().record.body)
        assertEquals(0 to 1, messages.syncToWatch())
        assertEquals(0 to 1, threads.syncToWatch())
        assertEquals(0 to 1, networks.syncToWatch())

        val reads = sms.reads
        assertEquals(ChatResult.Ok, history.refresh())
        assertEquals(reads, sms.reads)

        // Finding people and sending to them still work.
        sms.searchResults = listOf(chat("2"))
        sms.older = listOf(message("b", 2))
        val found = history.search("name").single()
        assertTrue(page(found).messages.isEmpty())
        val id = Uuid.random()
        assertEquals(ChatResult.Ok, history.sendToChat(id, found.id, "Hi"))
        assertNull(messages.getEntry(id))
    }

    @Test
    fun aReadInProgressIsNotSavedOnceHistoryIsOff() = runBlocking {
        sms.onRead = { setEnabled(false) }
        refresh(chat("1", message("a", 1)))
        assertTrue(threads.getAll().isEmpty())
    }

    private val whatsApp = ChatNetwork(3, "WhatsApp", null)
    private val signal = ChatNetwork(4, "Signal", null)

    @Test
    fun sourcesKeepTheirOwnChats() = runBlocking {
        beeper.read = ChatRead.Success(
            listOf(
                chat("1", message("w", 3)).copy(network = whatsApp),
                chat("room", message("s", 4)).copy(network = signal, isGroup = true),
            ),
            Instant.DISTANT_PAST,
        )
        refresh(chat("1", message("a", 1)))
        assertEquals(3 to 0, threads.syncToWatch())
        assertEquals(3 to 0, networks.syncToWatch())
        assertEquals(listOf(3, 1), threads.getAll().filter { it.sourceKey == "1" }.map { it.networkId }.sortedDescending())

        // Only the first source's chats were deleted.
        refresh()
        assertEquals(0 to 1, threads.syncToWatch())
        assertEquals(0 to 1, networks.syncToWatch())
        assertEquals(setOf("beeper"), threads.getAll().map { it.sourceId }.toSet())
    }

    @Test
    fun aNetworkComesBackWithItsChats() = runBlocking {
        beeper.read = ChatRead.Success(listOf(chat("1", message("w", 1)).copy(network = whatsApp)), Instant.DISTANT_PAST)
        assertEquals(ChatResult.Ok, history.refresh())
        networks.syncToWatch()
        beeper.read = ChatRead.Failed(ChatResult.Failed)
        val newer = (1..20).map { chat("$it", message("m$it", it + 1)) }
        refresh(*newer.toTypedArray())
        assertEquals(1 to 1, networks.syncToWatch())
        refresh(*newer.drop(1).toTypedArray())
        assertEquals(1 to 0, networks.syncToWatch())
    }

    @Test
    fun aRefreshWorksIfAnySourceDoes() = runBlocking {
        sms.read = ChatRead.Failed(ChatResult.NeedsPermission)
        assertEquals(ChatResult.Ok, history.refresh())
        beeper.onRead = { error("Offline") }
        assertEquals(ChatResult.NeedsPermission, history.refresh())
    }

    @Test
    fun aChangeRefreshesOnlyItsSource() = runBlocking {
        beeper.read = ChatRead.Success(listOf(chat("1", message("w", 1)).copy(network = whatsApp)), Instant.DISTANT_PAST)
        history.init()
        beeper.changes.subscriptionCount.first { it == 1 }
        beeper.changes.emit(Unit)
        withTimeout(5.seconds) { while (threads.getAll().isEmpty()) delay(10.milliseconds) }
        assertEquals(0, sms.reads)
        assertEquals(1, beeper.reads)
    }

    @Test
    fun pagingAndSendingUseTheChatsSource() = runBlocking {
        beeper.read = ChatRead.Success(listOf(chat("1", message("w", 2)).copy(network = whatsApp)), Instant.DISTANT_PAST)
        beeper.older = listOf(message("v", 1))
        sms.older = listOf(message("a", 1))
        refresh()
        val chat = threads.getAll().single()
        assertEquals(listOf("w", "v"), page(chat).messages.map { it.sourceKey })
        history.sendToChat(Uuid.random(), chat.id, "Hi")
        assertEquals(listOf("1"), beeper.sentTo)
        assertTrue(sms.sentTo.isEmpty())
    }

    @Test
    fun aFavouriteIsOnlyLinkedToThePhonesOwnSource() = runBlocking {
        val contact = ChatContact(Uuid.random(), "Al", "1", 0)
        db.chatContactDao().insertOrReplace(contact)
        beeper.read = ChatRead.Success(listOf(chat("1", message("w", 2)).copy(network = whatsApp)), Instant.DISTANT_PAST)
        refresh(chat("1", message("a", 1)))
        assertEquals(mapOf("sms" to contact.id, "beeper" to null), threads.getAll().associate { it.sourceId to it.contactId })
    }

    @Test
    fun searchCombinesSources() = runBlocking {
        sms.searchResults = listOf(chat("1"))
        beeper.searchResults = listOf(chat("1").copy(network = whatsApp, title = "Group", isGroup = true))
        assertEquals(listOf("sms", "beeper"), history.search("x").map { it.sourceId })
        beeper.onSearch = { error("Offline") }
        assertEquals(listOf("sms"), history.search("x").map { it.sourceId })
        sms.searchResults = emptyList()
        assertFailsWith<IllegalStateException> { history.search("x") }
        Unit
    }

    @Test
    fun aFavouriteWithoutACountryCodeIsLinkedToTheirChat() = runBlocking {
        val contact = ChatContact(Uuid.random(), "Al", "12", 0)
        db.chatContactDao().insertOrReplace(contact)
        history.sendToFavourite(Uuid.random(), contact.id, "Hi")
        val chat = thread("12")
        // The phone's own copy has the full number.
        refresh(chat("+4412", message("s", 1, "Hi", outgoing = true)))
        assertEquals(chat.id, threads.getAll().single().id)
        assertEquals(contact.id, thread("+4412").contactId)
        history.sendToFavourite(Uuid.random(), contact.id, "Again")
        assertEquals(1, threads.getAll().size)
        refresh(chat("+4412", message("s", 1, "Hi", outgoing = true)), chat("+112", message("b", 2)))
        assertNull(thread("+112").contactId)
    }

    @Test
    fun olderMessagesAreRecheckedAfterARead() = runBlocking {
        sms.canReadOlder = false
        now = NOW + 1000.seconds
        refresh(chat("1", message("a", 1), message("b", 2), message("c", 3)), chat("2", message("d", 4)))
        val newest = ChatRead.Success(listOf(chat("1", message("c", 3))), NOW + 5.seconds)
        sms.read = newest
        history.refresh()
        assertEquals(listOf<String?>("a", "b", "c"), keys("1"))
        val rechecked = CompletableDeferred<Unit>()
        sms.olderCheck = {
            // Arrives after the recheck started, so it's not in it.
            refresh(chat("1", message("c", 3), message("new", 999)), since = NOW + 5.seconds)
            rechecked.complete(Unit)
            ChatRead.Success(listOf(chat("1", message("a", 1), message("c", 3))), Instant.DISTANT_PAST)
        }
        history.init()
        sms.changes.subscriptionCount.first { it == 1 }
        sms.changes.emit(Unit)
        withTimeout(5.seconds) {
            rechecked.await()
            while (threads.getBySourceKey("sms", "2") != null) delay(10.milliseconds)
        }
        assertEquals(listOf<String?>("a", "c", "new"), keys("1"))
    }

    @Test
    fun chatsWithSimilarNumbersStaySeparate() = runBlocking {
        refresh(chat("+4412", message("a", 1)))
        repeat(2) {
            refresh(chat("+4412", message("a", 1)), chat("12", message("b", 2)))
            assertEquals(listOf<String?>("a"), keys("+4412"))
            assertEquals(listOf<String?>("b"), keys("12"))
        }
    }

    @Test
    fun turningHistoryOffTellsTheSource() = runBlocking {
        history.init()
        config.value = config.value.copy(watchConfig = config.value.watchConfig.copy(syncChatHistory = false))
        withTimeout(5.seconds) { while (sms.clears == 0) delay(10.milliseconds) }
    }
}
