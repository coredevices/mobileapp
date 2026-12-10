package io.rebble.libpebblecommon.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class MessagesReplyMatcherTest {
    private val sep = "\u001f"

    private val notifiedAt = Instant.parse("2026-12-07T10:00:05Z")

    private fun message(conversation: String, name: String, body: String, date: String = "2026-12-07T10:00:00Z") =
        listOf("guid", conversation, name, "author", "", body, date, "0", "iMessage").joinToString(sep)

    private fun oneToOne(sender: String, body: String?, messages: List<String>) =
        MessagesReplyMatcher.replyRecipients(sender, null, body, notifiedAt, messages, emptyList())?.single()

    private fun groupMessage(conversation: String, groupName: String, author: String, body: String) =
        listOf("guid", conversation, groupName, author, "", body, "2026-12-07T10:00:00Z", "0", "iMessage").joinToString(sep)

    private fun conversationLine(key: String, name: String, recipients: String) =
        listOf(key, name, "preview", "2026-12-07T10:00:00Z", "0", "", recipients).joinToString(sep)

    private val alex = "sms://open?addresses=%2B14155550101|iMessage;-;+14155550101"
    private val sam = "sms://open?addresses=sam%40example.com|"
    private val group = "sms://open?addresses=%2B14155550101,%2B14155550102|iMessage;+;chat999"

    @Test
    fun matchesByBody() {
        val handle = oneToOne(
            sender = "Alex",
            body = "See you at 6",
            messages = listOf(message(sam, "Sam", "Hello"), message(alex, "Alex", "See you at 6")),
        )
        assertEquals("+14155550101", handle)
    }

    @Test
    fun matchesTruncatedBody() {
        val handle = oneToOne(
            sender = "Sam",
            body = "This is a long message that…",
            messages = listOf(message(sam, "Sam", "This is a long message that goes on")),
        )
        assertEquals("sam@example.com", handle)
    }

    @Test
    fun sameBodyInTwoConversationsUsesSender() {
        val handle = oneToOne(
            sender = "Sam",
            body = "ok",
            messages = listOf(message(alex, "Alex", "ok"), message(sam, "Sam", "ok")),
        )
        assertEquals("sam@example.com", handle)
    }

    @Test
    fun bodyFromAnotherSenderFails() {
        val handle = oneToOne(
            sender = "Alex",
            body = "ok",
            messages = listOf(message(sam, "Sam", "ok")),
        )
        assertNull(handle)
    }

    @Test
    fun noBodyMatchFails() {
        val handle = oneToOne(
            sender = "Alex",
            body = "Edited later",
            messages = listOf(message(alex, "Alex", "Something else")),
        )
        assertNull(handle)
    }

    @Test
    fun oneToOneNotificationNeverGoesToAGroup() {
        val handle = oneToOne(
            sender = "Friends",
            body = "hi all",
            messages = listOf(message(group, "Friends", "hi all")),
        )
        assertNull(handle)
    }

    @Test
    fun sameBodyAndNameInTwoConversationsFails() {
        val other = "sms://open?addresses=%2B14155550199|"
        val handle = oneToOne(
            sender = "Alex",
            body = "ok",
            messages = listOf(message(alex, "Alex", "ok"), message(other, "Alex", "ok")),
        )
        assertNull(handle)
    }

    @Test
    fun handleFromSingleAddress() {
        assertEquals("+14155550101", MessagesReplyMatcher.oneToOneHandle("sms://open?address=+14155550101|"))
        assertEquals("+14155550101", MessagesReplyMatcher.oneToOneHandle("sms://open?address\u200e=\u202a+14155550101\u202c|"))
    }

    @Test
    fun handleFromGroupIdOnlyWhenItIsAHandle() {
        assertEquals("+14155550101", MessagesReplyMatcher.oneToOneHandle("sms://open?groupid=+14155550101|"))
        assertEquals("sam@example.com", MessagesReplyMatcher.oneToOneHandle("sms://open?groupid=sam%40example.com|"))
        assertNull(MessagesReplyMatcher.oneToOneHandle("sms://open?groupid=chat123456789|"))
    }

    @Test
    fun handleFromGuidWhenNoAddresses() {
        assertEquals("+14155550101", MessagesReplyMatcher.oneToOneHandle("|iMessage;-;+14155550101"))
        assertNull(MessagesReplyMatcher.oneToOneHandle("|iMessage;+;chat999"))
    }

    @Test
    fun groupFromAddresses() {
        val recipients = MessagesReplyMatcher.replyRecipients(
            sender = "Alex",
            group = "Friends",
            body = "hi all",
            notifiedAt = notifiedAt,
            messages = listOf(groupMessage(group, "Friends", "Alex", "hi all")),
            conversations = emptyList(),
        )
        assertEquals(listOf("+14155550101", "+14155550102"), recipients)
    }

    @Test
    fun groupFromRecipientRecords() {
        val key = "sms://open?groupid=chat123456789|"
        val people = "\u001e+14155550101\n+14155550199\u001d\n\u001e\u001dsam@example.com"
        val recipients = MessagesReplyMatcher.replyRecipients(
            sender = "Alex",
            group = "Friends",
            body = "hi all",
            notifiedAt = notifiedAt,
            messages = listOf(groupMessage(key, "Friends", "Alex", "hi all")),
            conversations = listOf(conversationLine(key, "Friends", people)),
        )
        assertEquals(listOf("+14155550101", "sam@example.com"), recipients)
    }

    @Test
    fun groupNeedsMatchingNameAndAuthor() {
        val messages = listOf(groupMessage(group, "Friends", "Alex", "hi all"))
        assertNull(MessagesReplyMatcher.replyRecipients("Sam", "Friends", "hi all", notifiedAt, messages, emptyList()))
        assertNull(MessagesReplyMatcher.replyRecipients("Alex", "Family", "hi all", notifiedAt, messages, emptyList()))
    }

    @Test
    fun groupNotificationNeverGoesToOneToOne() {
        val messages = listOf(groupMessage(alex, "Friends", "Alex", "hi all"))
        assertNull(MessagesReplyMatcher.replyRecipients("Alex", "Friends", "hi all", notifiedAt, messages, emptyList()))
    }

    @Test
    fun oldMessageIsIgnored() {
        val other = "sms://open?addresses=%2B14155550199|"
        val handle = oneToOne(
            sender = "Alex",
            body = "ok",
            messages = listOf(message(other, "Alex", "ok", date = "2026-12-06T09:00:00Z")),
        )
        assertNull(handle)
    }

    @Test
    fun sameBodyAndNameAtDifferentTimesUsesTheRecentOne() {
        val other = "sms://open?addresses=%2B14155550199|"
        val handle = oneToOne(
            sender = "Alex",
            body = "ok",
            messages = listOf(message(alex, "Alex", "ok"), message(other, "Alex", "ok", date = "2026-12-07T09:30:00Z")),
        )
        assertEquals("+14155550101", handle)
    }

    @Test
    fun dateWithOffsetMatches() {
        val handle = oneToOne(
            sender = "Alex",
            body = "ok",
            messages = listOf(message(alex, "Alex", "ok", date = "2026-12-07T05:01:00-05:00")),
        )
        assertEquals("+14155550101", handle)
    }

    @Test
    fun undatedMessageNeverMatches() {
        val handle = oneToOne(sender = "Alex", body = "ok", messages = listOf(message(alex, "Alex", "ok", date = "")))
        assertNull(handle)
    }

    @Test
    fun bodyFilterIsTheFirstLineWithoutEllipsis() {
        assertEquals("See you at 6", MessagesReplyMatcher.bodyFilter("  See you at 6\nbring snacks"))
        assertEquals("On my way", MessagesReplyMatcher.bodyFilter("On my way…"))
        assertNull(MessagesReplyMatcher.bodyFilter(" … "))
        assertNull(MessagesReplyMatcher.bodyFilter(null))
    }

    @Test
    fun bodyFilterDoesNotSplitASurrogatePair() {
        val body = "a".repeat(39) + "\uD83D\uDE00 more"
        assertEquals("a".repeat(39), MessagesReplyMatcher.bodyFilter(body))
    }
}
