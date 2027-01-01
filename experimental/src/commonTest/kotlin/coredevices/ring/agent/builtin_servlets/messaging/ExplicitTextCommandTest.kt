package coredevices.ring.agent.builtin_servlets.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ExplicitTextCommandTest {
    @Test
    fun textAndMessageResolveTheSameSpokenFavorite() {
        val favorites = listOf("Example Contact")
        val expected = ExplicitTextCommand("Example Contact", "I'll be home soon.")
        assertEquals(expected, parseExplicitTextCommand("Text Example Contact, I'll be home soon.", favorites))
        assertEquals(expected, parseExplicitTextCommand("Message Example Contact I'll be home soon.", favorites))
        assertEquals("", parseExplicitTextCommand("Text Example Contact", favorites)?.message)
        assertEquals("", parseExplicitTextCommand("Text Example Contact I'm ready.", listOf("Example", "Example Contact"))?.message)
        assertNull(parseExplicitTextCommand("Text size needs to increase.", favorites))
    }

    @Test
    fun recognizesSpokenAndTypedWifeAlias() {
        val expected = ExplicitTextCommand("wife", "I'll be home soon.")
        assertEquals(expected, parseExplicitTextCommand("Text wife: I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("text my wife I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("text wife, I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("text my wife saying I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("message my wife I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("send a text to my wife that I'll be home soon."))
    }

    @Test
    fun missingBodyStillReservesTheMessagingAction() {
        val expected = ExplicitTextCommand("wife", "")
        assertEquals(expected, parseExplicitTextCommand("Text wife"))
        assertEquals(expected, parseExplicitTextCommand("Text wife."))
        assertEquals(expected, parseExplicitTextCommand("Text wife: "))
        assertEquals(expected, parseExplicitTextCommand("Text wife saying"))
    }

    @Test
    fun recognizedRequestDoesNotRewriteMessageBody() {
        assertEquals(
            ExplicitTextCommand("Example Contact", "ETA: 8:30\nSee you soon!"),
            parseExplicitTextCommand("Text Example Contact: ETA: 8:30\nSee you soon!"),
        )
    }

    @Test
    fun scheduledRequestsStayInMessagesAndNeverUseTheImmediateSendPath() {
        val expected = ExplicitTextCommand("wife", "I'll be home soon.", scheduled = true)
        assertEquals(expected, parseExplicitTextCommand("In 20 minutes, text wife: I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("In twenty minutes text wife I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("Tomorrow at 5 p.m., message my wife: I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("Text wife at 5:30 p.m.: I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("Text wife in twenty five minutes that I'll be home soon."))
        assertEquals(expected, parseExplicitTextCommand("Schedule a text to my wife: I'll be home soon."))
        assertEquals(true, parseExplicitTextCommand("Text my wife in half an hour I'll be home soon.")?.scheduled)
        assertEquals(true, parseExplicitTextCommand("Text wife: I'll be home soon, send it at 5.")?.scheduled)
    }

    @Test
    fun aTimeMentionInTheMessageBodyIsNotASendTime() {
        assertEquals(
            ExplicitTextCommand("wife", "Call me at 5:30 if you can."),
            parseExplicitTextCommand("Text wife: Call me at 5:30 if you can."),
        )
        assertEquals(
            ExplicitTextCommand("wife", "Meet me in 20 minutes."),
            parseExplicitTextCommand("Message my wife: Meet me in 20 minutes."),
        )
    }

    @Test
    fun ordinaryNotesAndOtherWordsDoNotBecomeTexts() {
        assertNull(parseExplicitTextCommand("Buy milk and call home."))
        assertNull(parseExplicitTextCommand("Note: text wife when I get home."))
        assertNull(parseExplicitTextCommand("Reminder to text wife."))
        assertNull(parseExplicitTextCommand("Text wife-to-be"))
        assertNull(parseExplicitTextCommand("Text wife’s address"))
        assertNull(parseExplicitTextCommand("Text size needs to increase."))
    }

    @Test
    fun favoriteNicknameNormalizesDecorationsWithoutUsingPartialMatches() {
        assertEquals(NameMatch.Exact, nameMatch("wife", "Wife ❤️"))
        assertNotEquals(NameMatch.Exact, nameMatch("wife", "Wife Work"))
    }
}
