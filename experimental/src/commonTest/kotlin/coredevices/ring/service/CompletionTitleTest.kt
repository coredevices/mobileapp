package coredevices.ring.service

import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.index_notif_answered
import coredevices.mcp.data.SemanticResult
import coredevices.ring.data.IndexTimestamp
import coredevices.ring.data.InflightIndexNotification
import coredevices.ring.data.NoteShortcutType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class CompletionTitleTest {
    private fun completion(vararg actions: SemanticResult) = InflightIndexNotification.AgentComplete(
        id = 1,
        pressedTimestamp = IndexTimestamp(Instant.fromEpochMilliseconds(0), IndexTimestamp.Source.RemoteDevice),
        recordingId = 1L,
        userText = "A synthetic note",
        pressToRXLatency = null,
        actionsTaken = actions.toList(),
        shortcutAction = NoteShortcutType.SendToMe,
    )

    @Test
    fun namesTheDestinationOfTheLastAction() = runTest {
        val note = SemanticResult.ListItemCreation("note", destination = "Muse")
        val task = SemanticResult.TaskCreation("task", deadline = null, destination = "Team Inbox")
        assertEquals("Sent to Muse", completion(note).completionTitle(false))
        assertEquals("Sent to Team Inbox", completion(note, task).completionTitle(false))
    }

    @Test
    fun unnamedNotesKeepTheirUsualTitle() = runTest {
        for (destination in listOf(null, " ")) {
            val note = SemanticResult.ListItemCreation("note", destination = destination)
            val title = completion(note).completionTitle(false, actionText = { action ->
                assertEquals(note, action)
                "existing note title"
            })
            assertEquals("existing note title", title)
        }
    }

    @Test
    fun answersAndDebugTextTakePrecedence() = runTest {
        val result = completion(SemanticResult.ListItemCreation("note", destination = "Muse"))
            .copy(answer = "A synthetic answer")
        val title = result.completionTitle(false, resourceText = { resource ->
            assertEquals(Res.string.index_notif_answered, resource)
            "answer title"
        })
        assertEquals("answer title", title)
        assertEquals(result.userText, result.completionTitle(true))
    }
}
