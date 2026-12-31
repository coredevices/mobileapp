package io.rebble.libpebblecommon.chat

import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.entity.ChatMessage
import io.rebble.libpebblecommon.database.entity.ChatPhoto
import io.rebble.libpebblecommon.database.entity.ChatThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val ME = "+447700900000"
private const val AL = "+447700900001"
private const val BO = "+447700900002"
private const val CY = "+447700900003"
private const val GROUP_ID = "c0ffee@rcs.example"

private fun at(seconds: Long) = Instant.fromEpochSeconds(1_800_000_000 + seconds)

private class FakeSms : SmsProvider {
    override var canRead = true
    override val changes = emptyFlow<Unit>()
    var threads = listOf<SmsThread>()
    var unread = mapOf<Long, Int>()
    val sms = mutableMapOf<Long, List<SmsRow>>()
    val mms = mutableMapOf<Long, List<MmsRow>>()
    // Al is saved without a country code.
    val contacts = listOf(SmsContact("Al", "(07700) 900001", pictureId = 1), SmsContact("Bo", BO, pictureId = 2), SmsContact("Cy", CY))
    val pictures = mutableMapOf(1L to byteArrayOf(1), 2L to byteArrayOf(2))
    var own: String? = ME

    override suspend fun threads() = threads
    override suspend fun unread() = unread
    override suspend fun sms(threadIds: List<Long>, until: Instant?, limit: Int) =
        threadIds.flatMap { sms[it].orEmpty() }.filter { until == null || it.date <= until }.sortedByDescending { it.date }.take(limit)
    override suspend fun mms(threadIds: List<Long>, until: Instant?, limit: Int, withAddresses: Boolean) =
        threadIds.flatMap { mms[it].orEmpty() }.filter { until == null || it.date <= until }.sortedByDescending { it.date }.take(limit)
            .map { if (withAddresses) it else it.copy(from = null, to = emptyList()) }
    var contactReads = 0
    override suspend fun contacts() = contacts.also { contactReads++ }
    override suspend fun contactPictures(ids: List<Long>) = pictures.filterKeys { it in ids }
    override suspend fun photo(source: String) = source.encodeToByteArray()
    override suspend fun findContacts(query: String, limit: Int) = listOf("Al" to AL, "Al (work)" to "07700 900001", "Bo" to BO)
    override fun e164(number: String): String? {
        val digits = number.filter { it.isDigit() || it == '+' }
        return when {
            digits.startsWith("+44") -> digits
            digits.startsWith("07") -> "+44" + digits.drop(1)
            else -> null
        }
    }
    override fun ownNumber() = own
}

private class FakePlatform : ChatPlatform {
    override val availability = MutableStateFlow(ChatAvailability.Ready)
    val sent = mutableListOf<Pair<String, String>>()
    override suspend fun send(number: String, text: String) = sent.add(number to text)
}

class SmsChatSourceTest {
    private val provider = FakeSms()
    private val platform = FakePlatform()
    private val source = SmsChatSource(provider, platform, LibPebbleStringsFlow(MutableStateFlow(LibPebbleStrings())))

    private fun sms(id: Long, seconds: Long, address: String = AL, outgoing: Boolean = false) =
        SmsRow(id, at(seconds), outgoing, address, "sms $id")

    private fun mms(
        id: Long,
        seconds: Long,
        from: String? = null,
        to: List<String> = emptyList(),
        outgoing: Boolean = false,
        parts: List<MmsPart> = listOf(MmsPart("text/plain", "mms $id")),
    ) = MmsRow(id, at(seconds), outgoing, parts, from, to)

    private suspend fun read(chats: Int = 20, messages: Int = 10) = assertIs<ChatRead.Success>(source.readChats(chats, messages))

    private fun stored(chat: SourceChat) = ChatThread(
        Uuid.random(), 1, source.id, chat.key, chat.addresses, chat.title, chat.isGroup, chat.canSend, 0, null, null,
    )

    @Test
    fun threadsWithTheSamePersonAreOneChat() = runTest {
        provider.threads = listOf(SmsThread(1, at(5), listOf("07700 900001")), SmsThread(2, at(9), listOf(AL)))
        provider.sms[1] = listOf(sms(1, 1), sms(2, 5, outgoing = true))
        provider.mms[2] = listOf(mms(7, 9))
        provider.unread = mapOf(1L to 1, 2L to 2)
        val chat = read().chats.single()
        assertEquals(AL, chat.key)
        assertEquals("Al", chat.title)
        assertEquals(listOf("mms:7", "sms:2", "sms:1"), chat.messages.map { it.key })
        assertEquals(listOf(false, true, false), chat.messages.map { it.outgoing })
        assertEquals(3, chat.unread)
        assertTrue(chat.canSend && !chat.isGroup && chat.complete)
        assertEquals(chat.key, source.chatWith("Al", "07700900001").key)

        source.send(stored(chat), null, "Hi")
        assertEquals(listOf(AL to "Hi"), platform.sent)
    }

    @Test
    fun onlyPhoneNumbersCanBeRepliedTo() = runTest {
        provider.threads = listOf(SmsThread(1, at(2), listOf("VODAFONE")), SmsThread(2, at(1), listOf("60075")))
        provider.sms[1] = listOf(sms(1, 2, "VODAFONE"))
        provider.sms[2] = listOf(sms(2, 1, "60075"))
        assertEquals(listOf("vodafone" to false, "60075" to true), read().chats.map { it.key to it.canSend })
        assertEquals(listOf("VODAFONE", "60075"), read().chats.map { it.title })
    }

    @Test
    fun anRcsGroupIsNamedAfterItsMembers() = runTest {
        provider.threads = listOf(SmsThread(3, at(2), listOf(GROUP_ID)))
        provider.mms[3] = listOf(mms(2, 2, from = BO, to = listOf(ME, AL)), mms(1, 1, from = ME, to = listOf(BO, AL), outgoing = true))
        val chat = read().chats.single()
        assertEquals("Al, Bo", chat.title)
        assertTrue(chat.isGroup)
        assertFalse(chat.canSend)
        assertEquals(listOf("Bo", null), chat.messages.map { it.sender })

        provider.own = null
        assertEquals("Al, Bo", read().chats.single().title)
        assertEquals(listOf("Bo", null), source.readOlderMessages(stored(chat), null, 10).map { it.sender })
    }

    @Test
    fun anEmailIsNotAGroup() = runTest {
        provider.threads = listOf(SmsThread(3, at(1), listOf("Al@Example.com")))
        provider.mms[3] = listOf(mms(1, 1, from = "al@example.com", to = listOf(ME)))
        val chat = read().chats.single()
        assertEquals("Al@Example.com", chat.title)
        assertFalse(chat.isGroup || chat.canSend)
    }

    @Test
    fun anMmsGroupIsKeyedByItsThread() = runTest {
        provider.threads = listOf(SmsThread(4, at(1), listOf(BO, AL)))
        provider.mms[4] = listOf(mms(1, 1, from = AL, to = listOf(ME, BO)))
        val chat = read().chats.single()
        assertEquals(listOf("thread:4", "Al, Bo"), listOf(chat.key, chat.title))
        assertEquals("Al", chat.messages.single().sender)
        assertTrue(chat.isGroup)
    }

    @Test
    fun attachmentsAreShownAsText() = runTest {
        val smil = MmsPart("application/smil", "<smil/>")
        val photo = MmsPart("image/jpeg", null)
        provider.threads = listOf(SmsThread(1, at(2), listOf(AL)))
        provider.mms[1] = listOf(
            mms(2, 2, parts = listOf(smil, photo, photo)),
            mms(1, 1, parts = listOf(smil, photo, MmsPart("text/plain", "Look"))),
        )
        assertEquals(listOf("Attachment", "Look\nAttachment"), read().chats.single().messages.map { it.body })
    }

    @Test
    fun photosAreListedAndOnlyOtherAttachmentsAreText() = runTest {
        val photo = ChatPhoto("5", 300, 200)
        val part = MmsPart("image/jpeg", null, photo)
        provider.threads = listOf(SmsThread(1, at(3), listOf(AL)))
        provider.mms[1] = listOf(
            mms(3, 3, parts = listOf(part, MmsPart("video/mp4", null))),
            mms(2, 2, parts = listOf(part, MmsPart("text/plain", "Look"))),
            mms(1, 1, parts = listOf(part)),
        )
        val chat = read().chats.single()
        assertEquals(listOf("Attachment", "Look", ""), chat.messages.map { it.body })
        assertEquals(List(3) { listOf(photo) }, chat.messages.map { it.photos })
        assertEquals(listOf(photo), source.readOlderMessages(stored(chat), null, 1).single().photos)
        assertEquals("5", source.photo(stored(chat), photo)?.decodeToString())
    }

    private suspend fun avatars() = read().chats.map { chat -> source.avatar(stored(chat)).map { it.single().toInt() } }

    @Test
    fun aChatHasItsContactsPicture() = runTest {
        provider.threads = listOf(SmsThread(1, at(2), listOf(AL)), SmsThread(2, at(1), listOf(CY)))
        provider.sms[1] = listOf(sms(1, 2))
        provider.sms[2] = listOf(sms(2, 1, CY))
        val (al, cy) = read().chats
        assertNotNull(al.avatarHash)
        assertNull(cy.avatarHash)
        assertEquals(listOf(listOf(1), listOf()), avatars())
        assertEquals(al.avatarHash, read().chats.first().avatarHash)

        provider.pictures[1] = byteArrayOf(9)
        assertNotEquals(al.avatarHash, read().chats.first().avatarHash)
    }

    @Test
    fun aGroupHasItsMembersPictures() = runTest {
        provider.threads = listOf(
            SmsThread(1, at(3), listOf(BO, CY, AL)), SmsThread(2, at(2), listOf(AL, CY)), SmsThread(3, at(1), listOf(GROUP_ID)),
        )
        provider.mms[1] = listOf(mms(1, 3, from = AL))
        provider.mms[2] = listOf(mms(2, 2, from = AL))
        provider.mms[3] = listOf(mms(3, 1, from = BO, to = listOf(ME, AL)))
        assertEquals(listOf(listOf(1, 2), listOf(), listOf(1, 2)), avatars())
        assertEquals(listOf(true, false, true), read().chats.map { it.avatarHash != null })
    }

    @Test
    fun contactsAreNotReadAgainForEachPicture() = runTest {
        provider.threads = listOf(SmsThread(1, at(2), listOf(AL, BO)), SmsThread(2, at(1), listOf(BO)))
        provider.mms[1] = listOf(mms(1, 2, from = AL))
        provider.sms[2] = listOf(sms(2, 1, BO))
        val chats = read().chats.map(::stored)
        assertEquals(listOf(2, 1), chats.map { source.avatar(it).size })
        assertEquals(1, provider.contactReads)

        // As after a restart, before the first read.
        val restarted = SmsChatSource(provider, platform, LibPebbleStringsFlow(MutableStateFlow(LibPebbleStrings())))
        repeat(2) { assertEquals(listOf(2, 1), chats.map { restarted.avatar(it).size }) }
        assertEquals(3, provider.contactReads)
    }

    @Test
    fun messagesFromTheSameSecondStayInOrder() = runTest {
        provider.threads = listOf(SmsThread(1, at(1), listOf(AL)))
        provider.mms[1] = listOf(mms(1001, 1), mms(1003, 1), mms(1002, 1))
        val messages = read().chats.single().messages
        assertEquals(listOf("mms:1003", "mms:1002", "mms:1001"), messages.map { it.key })
        assertEquals(3, messages.map { it.time }.toSet().size)
        assertEquals(messages, read().chats.single().messages)
    }

    @Test
    fun aLimitedReadSaysWhatItCovers() = runTest {
        provider.threads = listOf(
            SmsThread(1, at(30), listOf(AL)),
            // Only a draft.
            SmsThread(2, at(25), listOf("07700900009")),
            SmsThread(3, at(20), listOf(BO)),
            SmsThread(4, at(10), listOf("07700900003")),
        )
        provider.sms[1] = listOf(sms(1, 30), sms(2, 29), sms(3, 28))
        provider.sms[3] = listOf(sms(4, 20, BO))
        provider.sms[4] = listOf(sms(5, 10, "07700900003"))
        val limited = read(chats = 2, messages = 2)
        assertEquals(listOf(AL, BO), limited.chats.map { it.key })
        assertEquals(listOf(false, true), limited.chats.map { it.complete })
        assertEquals(at(20), limited.completeSince)
        assertEquals(setOf(AL, "+447700900009", BO, "+447700900003"), limited.allKeys)
        assertEquals(Instant.DISTANT_PAST, read(chats = 3).completeSince)
    }

    @Test
    fun olderMessagesContinueFromTheOldest() = runTest {
        provider.threads = listOf(SmsThread(1, at(5), listOf(AL)))
        provider.sms[1] = listOf(sms(1, 1), sms(3, 3), sms(5, 5))
        provider.mms[1] = listOf(mms(2, 2), mms(4, 4))
        val chat = stored(read().chats.single())
        val oldest = ChatMessage(Uuid.random(), chat.id, "sms:3", at(3).asMillisecond(), false, "", null, emptyList())
        assertEquals(listOf("sms:3", "mms:2"), source.readOlderMessages(chat, oldest, 2).map { it.key })
        assertEquals(emptyList(), source.readOlderMessages(chat.copy(sourceKey = BO), null, 2))
    }

    @Test
    fun searchReturnsEachNumberOnce() = runTest {
        assertEquals(listOf("Al", "Bo"), source.searchChats("x", 10).map { it.title })
    }

    @Test
    fun readingNeedsPermission() = runTest {
        provider.canRead = false
        assertEquals(ChatRead.Failed(ChatResult.NeedsPermission), source.readChats(20, 10))
    }
}
