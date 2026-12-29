package io.rebble.libpebblecommon.chat

import com.russhwolf.settings.MapSettings
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatThread
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val ME = "8A6E0804-2BD0-4672-B79D-D97027F9071A"
private const val ALEX = "sms://open?addresses=%2B14155550101|"
private const val SAM = "sms://open?groupid=sam%40example.com|"
private const val FRIENDS = "sms://open?groupid=chat123456789|"
private val START = Instant.parse("2026-12-07T10:00:00Z")

private class FakeMessages : ChatPlatform {
    override val availability = MutableStateFlow(ChatAvailability.Ready)
    var newest: List<String>? = emptyList()
    var withRecipients = emptyList<String>()
    val readsBefore = mutableListOf<Instant?>()
    val newestBefore = mutableListOf<Instant?>()
    val sent = mutableListOf<Pair<String, String>>()

    override suspend fun readNewestMessages(limit: Int, before: Instant?): ShortcutResult? {
        newestBefore += before
        return newest?.let { lines ->
            val dated = lines.filter { before == null || Instant.parse(it.split('\u001f')[6]) < before }
            ShortcutResult(true, 4, messages = dated.take(limit))
        }
    }
    override suspend fun readMessages(bodyFilter: String, before: Instant?, limit: Int?): ShortcutResult {
        readsBefore += before
        return ShortcutResult(true, 4, messages = withRecipients)
    }
    override suspend fun send(number: String, text: String): Boolean {
        sent += number to text
        return true
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class IMessageChatSourceTest {
    private val platform = FakeMessages()
    private var now = START + 1.days
    private val source = IMessageChatSource(
        platform, LibPebbleStringsFlow(MutableStateFlow(LibPebbleStrings())), MapSettings(),
        object : Clock { override fun now() = this@IMessageChatSourceTest.now },
    )

    private fun line(
        conversation: String, name: String, author: String, body: String, second: Int = 0, recipients: String = "",
    ) = listOf("", conversation, name, author, "", body, (START + second.seconds).toString(), "", "", recipients).joinToString("\u001f")

    /** [lines] are newest first. */
    private suspend fun read(vararg lines: String): ChatRead.Success {
        platform.newest = lines.toList()
        return source.readChats(20, 10) as ChatRead.Success
    }

    private fun stored(chat: SourceChat) = ChatThread(
        id = Uuid.random(), networkId = chat.network.id, sourceId = source.id, sourceKey = chat.key, addresses = chat.addresses,
        title = chat.title, isGroup = chat.isGroup, canSend = chat.canSend, unread = 0, contactId = null, avatarHash = null,
    )

    private fun stored(message: SourceMessage) = ChatMessage(
        id = Uuid.random(), chatId = Uuid.random(), sourceKey = message.key, timestamp = message.time.asMillisecond(),
        outgoing = message.outgoing, body = message.body, sender = message.sender, photos = emptyList(),
    )

    @Test
    fun messagesAreGroupedIntoChats() = runTest {
        val read = read(
            line(FRIENDS, "Friends", "Alex", "Hi all", 4),
            line(ALEX, "Alex", ME, "Hello", 3),
            line(SAM, "Sam", "Sam", "\uFFFC", 2),
            line(ALEX, "Alex", "Alex", "Hi", 1),
            line(FRIENDS, "Friends", ME, "Hey", 0),
        )
        val (friends, alex, sam) = read.chats
        assertEquals(listOf("Friends", "Alex", "Sam"), read.chats.map { it.title })
        assertEquals(listOf(true, false, false), read.chats.map { it.isGroup })
        assertTrue(read.chats.all { it.canSend && !it.complete })
        assertEquals(listOf("+14155550101"), alex.addresses)
        assertEquals(listOf("sam@example.com"), sam.addresses)
        assertEquals(listOf(false to "Hi", true to "Hello"), alex.messages.map { it.outgoing to it.body })
        assertEquals(listOf(null, "Alex"), friends.messages.map { it.sender })
        assertEquals("Attachment", sam.messages.single().body)
        assertEquals(START + 999.milliseconds, read.completeSince)
    }

    @Test
    fun ownNumberIsOutgoingAndUnnamedPeopleAreNot() = runTest {
        val chat = read(
            line(ALEX, "+1 (415) 555-0101", "+1 (415) 555-0101", "In", 1),
            line(ALEX, "+1 (415) 555-0101", "+14155550199", "Out", 0),
        ).chats.single()
        assertEquals(listOf("Out" to true, "In" to false), chat.messages.map { it.body to it.outgoing })
    }

    @Test
    fun messagesFromTheSameSecondStayDistinctAndKeepTheirKeys() = runTest {
        val first = read(line(ALEX, "Alex", "Alex", "ok"), line(ALEX, "Alex", "Alex", "ok")).chats.single().messages
        assertEquals(2, first.map { it.key }.distinct().size)
        assertEquals(listOf(START, START + 1.milliseconds), first.map { it.time })
        val second = read(
            line(ALEX, "Alex", "Alex", "new"), line(ALEX, "Alex", "Alex", "ok"), line(ALEX, "Alex", "Alex", "ok"),
        ).chats.single().messages
        assertEquals(first, second.take(2))
        assertEquals("new", second.last().body)
    }

    @Test
    fun aFullReadLeavesOutItsOldestSecond() = runTest {
        val lines = (50 downTo 2).map { line(ALEX, "Alex", "Alex", "m$it", it) } + line(SAM, "Sam", "Sam", "Hi", 1)
        val read = read(*lines.toTypedArray())
        assertEquals("Alex", read.chats.single().title)
        assertEquals(START + 1999.milliseconds, read.completeSince)
    }

    @Test
    fun olderMessagesAreRecheckedDaily() = runTest {
        platform.newest = (120 downTo 1).map { line(ALEX, "Alex", "Alex", "m$it", it) }
        val read = source.recheckOlder()!!
        assertEquals((1..120).map { "m$it" }, read.chats.single().messages.map { it.body })
        assertEquals(START + 1999.milliseconds, read.completeSince)
        // Each starts with the second the last one might have been cut off in.
        assertEquals(listOf(null, START + 72.seconds, START + 23.seconds), platform.newestBefore)
        assertEquals(null, source.recheckOlder())
        source.cleared()
        assertEquals(120, source.recheckOlder()?.chats?.single()?.messages?.size)
        now += 25.hours
        assertEquals(120, source.recheckOlder()?.chats?.single()?.messages?.size)
    }

    @Test
    fun aRecheckStopsAfterTenReadsOrAFailure() = runTest {
        platform.newest = (900 downTo 1).map { line(ALEX, "Alex", "Alex", "m$it", it) }
        assertEquals(490, source.recheckOlder()?.chats?.single()?.messages?.size)
        assertEquals(10, platform.newestBefore.size)
        now += 2.days
        platform.newest = null
        assertEquals(null, source.recheckOlder())
        // Tried again next time.
        platform.newest = listOf(line(ALEX, "Alex", "Alex", "Hi"))
        assertEquals(1, source.recheckOlder()?.chats?.single()?.messages?.size)
    }

    @Test
    fun anEmptyReadDeletesNothing() = runTest {
        assertEquals(ChatRead.Success(emptyList(), Instant.DISTANT_FUTURE), read())
        assertEquals(ChatRead.Success(emptyList(), Instant.DISTANT_FUTURE), read("not a message"))
    }

    @Test
    fun failures() = runTest {
        platform.newest = null
        assertEquals(ChatRead.Failed(ChatResult.Failed), source.readChats(20, 10))
        platform.availability.value = ChatAvailability.NeedsShortcutUpdate
        assertEquals(ChatRead.Failed(ChatResult.NeedsSetup), source.readChats(20, 10))
    }

    @Test
    fun aFavouriteWithoutACountryCodeIsTheSameChat() = runTest {
        val chat = read(line(ALEX, "Alex", "Alex", "Hi")).chats.single()
        fun isAlex(number: String) = source.isSamePerson(chat.key, source.chatWith("Alex", number).key)
        assertTrue(isAlex("(415) 555-0101"))
        assertTrue(isAlex("1 415 555 0101"))
        assertFalse(isAlex("(215) 555-0101"))
        assertFalse(isAlex("+44 415 555 0101"))
        assertFalse(isAlex("0101"))
        assertTrue(source.isSamePerson("+33612345678", source.chatWith("Jo", "06 12 34 56 78").key))
        assertTrue(source.isSamePerson("+4512345678", source.chatWith("Bo", "12 34 56 78").key))
        assertFalse(source.isSamePerson("bank5550101", "5550101"))
        assertEquals("sam@example.com", source.chatWith("Sam", "Sam@Example.com").key)
        assertFalse(source.chatWith("Bank", "VODAFONE").canSend)
    }

    @Test
    fun aGroupsMembersAreReadToSendToIt() = runTest {
        val chat = read(line(FRIENDS, "Friends", "Alex", "Hi", 5)).chats.single()
        val people = "\u001e+14155550101\u001d\u001e\u001dsam@example.com"
        platform.withRecipients = listOf(
            line(ALEX, "Alex", "Alex", "Hi", 5, "\u001e+14155550101\u001d"),
            line(FRIENDS, "Friends", "Alex", "Hi", 5, people),
        )
        assertTrue(source.send(stored(chat), stored(chat.messages.single()), "Yo"))
        assertEquals(listOf<Instant?>(START + 6.seconds), platform.readsBefore)
        assertEquals(listOf("+14155550101, sam@example.com" to "Yo"), platform.sent)

        platform.withRecipients = emptyList()
        assertFalse(source.send(stored(chat), stored(chat.messages.single()), "Yo"))
        assertEquals(1, platform.sent.size)
    }

    @Test
    fun aPersonIsSentToDirectly() = runTest {
        val chat = read(line(ALEX, "Alex", "Alex", "Hi")).chats.single()
        assertTrue(source.send(stored(chat), null, "Yo"))
        assertTrue(platform.readsBefore.isEmpty())
        assertEquals(listOf("+14155550101" to "Yo"), platform.sent)
    }

    @Test
    fun groupIds() {
        assertEquals("chat123456789", MessagesReplyMatcher.groupId(FRIENDS))
        assertEquals("chat999", MessagesReplyMatcher.groupId("sms://open?addresses=%2B14155550101,%2B14155550102|iMessage;+;chat999"))
        assertEquals("+1,+2", MessagesReplyMatcher.groupId("sms://open?addresses=%2B2,%2B1|"))
        assertEquals(null, MessagesReplyMatcher.groupId(ALEX))
        assertEquals(null, MessagesReplyMatcher.groupId("|"))
    }

    @Test
    fun notificationsAreReadTogetherAndNotTooOften() = runTest {
        var changes = 0
        backgroundScope.launch { source.changes.collect { changes++ } }
        runCurrent()
        changes = 0
        source.notificationPosted("com.example")
        advanceTimeBy(20.seconds)
        assertEquals(0, changes)
        repeat(3) { source.notificationPosted("com.apple.MobileSMS") }
        advanceTimeBy(2.seconds)
        assertEquals(1, changes)
        source.notificationPosted("com.apple.MobileSMS")
        advanceTimeBy(5.seconds)
        assertEquals(1, changes)
        advanceTimeBy(10.seconds)
        assertEquals(2, changes)
    }

    @Test
    fun readsAtStartIfSetUp() = runTest {
        var changes = 0
        backgroundScope.launch { source.changes.collect { changes++ } }
        runCurrent()
        assertEquals(1, changes)
    }

    @Test
    fun finishingSetupReads() = runTest {
        platform.availability.value = ChatAvailability.NeedsShortcut
        var changes = 0
        backgroundScope.launch { source.changes.collect { changes++ } }
        runCurrent()
        assertEquals(0, changes)
        platform.availability.value = ChatAvailability.Ready
        runCurrent()
        assertEquals(1, changes)
    }
}
