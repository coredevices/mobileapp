package coredevices.ring.agent.builtin_servlets.messaging

import io.rebble.libpebblecommon.plugin.PluginErrors
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class MessagingServletTest {
    @Test
    fun `texting is hidden from plugins and refused if called`() = runTest {
        assertFalse(MessagingServlet.actions.any { it.name == SendTextMessageTool.TOOL_NAME })
        val result = MessagingServlet.invoke(SendTextMessageTool.TOOL_NAME, JsonObject(emptyMap()))
        assertEquals(PluginErrors.PERMISSION_DENIED, result.code)
    }
}
