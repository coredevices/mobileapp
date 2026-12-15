package io.rebble.libpebblecommon.notification

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationSenderTest {
    @Test
    fun conversationTitleWinsRegardlessOfGroupFlag() {
        assertEquals(
            "PG | Elite",
            selectSender(
                conversationTitle = "PG | Elite",
                isGroupConversation = true,
                newestIncomingSender = "Aloha",
            ),
        )
        assertEquals(
            "PG | Elite",
            selectSender(
                conversationTitle = "PG | Elite",
                isGroupConversation = false,
                newestIncomingSender = "Aloha",
            ),
        )
    }

    @Test
    fun messageCountSuffixIsStripped() {
        assertEquals("Famille", stripMessageCount("Famille (3 messages)"))
        assertEquals("Team (2023)", stripMessageCount("Team (2023)"))
    }

    @Test
    fun blankConversationTitleIsIgnored() {
        assertEquals(
            "Anna",
            selectSender(conversationTitle = " ", isGroupConversation = false, newestIncomingSender = "Anna"),
        )
    }

    @Test
    fun directConversationUsesNewestIncomingSender() {
        assertEquals(
            "Anna",
            selectSender(conversationTitle = null, isGroupConversation = false, newestIncomingSender = "Anna"),
        )
    }

    @Test
    fun groupConversationWithoutTitleIsNull() {
        assertNull(selectSender(conversationTitle = null, isGroupConversation = true, newestIncomingSender = "Aloha"))
    }

    @Test
    fun nothingKnownIsNull() {
        assertNull(selectSender(conversationTitle = null, isGroupConversation = false, newestIncomingSender = null))
    }

    @Test
    fun longGroupSenderIsShortenedSoPersonFits() {
        val sender = "Quiet Lakeside & Friends #garden-dev-updates-channel-xx"
        val short = "Quiet Lakeside & Friends #garden-dev-…"
        assertEquals("$short: QuillFernbright" to short, fitGroupTitle("$sender: QuillFernbright", sender))
        // Same Sender for every person in the chat, so the watch history keeps them together
        assertEquals("$short: Al" to short, fitGroupTitle("$sender: Al", sender))
    }

    @Test
    fun longSenderIsShortenedTheSameWayInEveryTitle() {
        val sender = "Quiet Lakeside & Friends #garden-dev-updates-channel-xx"
        val short = "Quiet Lakeside & Friends #garden-dev-…"
        assertEquals(short to short, fitGroupTitle(sender, sender))
        assertEquals("Ping" to short, fitGroupTitle("Ping", sender))
    }

    @Test
    fun shortSendersAreUnchanged() {
        assertEquals("Friends: Bob" to "Friends", fitGroupTitle("Friends: Bob", "Friends"))
        assertEquals("Bob" to "Friends", fitGroupTitle("Bob", "Friends"))
        assertEquals("Bob" to null, fitGroupTitle("Bob", null))
    }
}
