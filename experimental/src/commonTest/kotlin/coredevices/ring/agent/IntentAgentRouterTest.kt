package coredevices.ring.agent

import com.russhwolf.settings.MapSettings
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.index_button_mode_activated
import coreapp.ring.generated.resources.index_button_mode_active
import coreapp.ring.generated.resources.index_button_mode_ambiguous
import coreapp.ring.generated.resources.index_button_mode_command
import coreapp.ring.generated.resources.index_button_mode_command_back
import coreapp.ring.generated.resources.index_button_mode_command_named
import coreapp.ring.generated.resources.index_button_mode_skipped
import coreapp.ring.generated.resources.index_button_mode_unknown
import coreapp.ring.generated.resources.settings_button_mode_default
import coredevices.indexai.agent.Agent
import coredevices.indexai.agent.systemone.SystemOneAgent
import coredevices.indexai.agent.systemone.SystemOneAnswer
import coredevices.indexai.agent.systemone.SystemOneAnswers
import coredevices.indexai.agent.systemone.SystemOneException
import coredevices.indexai.agent.systemone.SystemOneQuestion
import coredevices.indexai.data.entity.ConversationMessageDocument
import coredevices.indexai.data.entity.MessageRole
import coredevices.mcp.SessionContext
import coredevices.mcp.client.McpSession
import coredevices.ring.database.PreferencesImpl
import coredevices.ring.service.button.DEFAULT_BUTTON_MODE_ID
import coredevices.ring.service.button.GestureRoutingPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.JsonElement
import org.jetbrains.compose.resources.StringResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class IntentAgentRouterTest {
    private class FakeAgent(override val isCloud: Boolean) : Agent {
        override val label = "fake"
        override val conversation: SharedFlow<List<ConversationMessageDocument>> = MutableSharedFlow()

        override suspend fun send(
            input: String,
            mcpSession: McpSession,
            sessionContext: SessionContext,
            includePromptsFromMcps: Map<String, Set<String>>,
            skipToolExecution: Boolean,
        ) = Unit

        override suspend fun addMessage(message: ConversationMessageDocument) = Unit
    }

    private class FakeSystemOneAgent(private val answer: suspend () -> String) : SystemOneAgent {
        var calls = 0

        override suspend fun decide(state: JsonElement, questions: List<SystemOneQuestion<*>>): SystemOneAnswers {
            calls++
            val choice = answer()
            return SystemOneAnswers.of(
                questions,
                mapOf(RecordingIntentClassifier.QUESTION to SystemOneAnswer.Choice(choice, 0.9, mapOf(choice to 0.9))),
            )
        }
    }

    private val search = FakeAgent(isCloud = true)
    private val cloud = FakeAgent(isCloud = true)
    private val settings = MapSettings()
    private val routing = GestureRoutingPreferences(settings, PreferencesImpl(settings))
    private val english = mapOf(
        Res.string.index_button_mode_command to "Switch to mode %1\$s",
        Res.string.index_button_mode_command_named to "Switch to %1\$s mode",
        Res.string.index_button_mode_command_back to "Switch back to %1\$s mode",
        Res.string.settings_button_mode_default to "Default",
    )
    private val french = mapOf(
        Res.string.index_button_mode_command to "Passe en mode %1\$s",
        Res.string.index_button_mode_command_named to "Active le mode %1\$s",
        Res.string.index_button_mode_command_back to "Repasse en mode %1\$s",
        Res.string.settings_button_mode_default to "Par défaut",
    )

    private suspend fun TestScope.route(
        default: Agent,
        systemOne: SystemOneAgent,
        canCapture: Boolean = true,
        text: String = "Who won the game last night?",
        strings: Map<StringResource, String> = english,
    ): Agent = IntentAgentRouter(
        RecordingIntentClassifier(systemOne), routing, { emptyList() }, { strings.getValue(it) },
    ) { search }.route(default, text, McpSession(emptyList(), this), canCapture)

    @Test
    fun modeCommandsBypassClassificationAndOnlySwitchAtExecution() = runTest {
        val systemOne = FakeSystemOneAgent { error("Unexpected classification") }
        routing.createMode("Marche rapide")
        val walk = routing.modeState.value.activeModeId
        routing.selectMode(DEFAULT_BUTTON_MODE_ID)
        val command = route(cloud, systemOne, text = "  PASSE en mode marche   rapide ! ", strings = french)
        assertIs<ButtonModeAgent>(command)
        assertEquals(DEFAULT_BUTTON_MODE_ID, routing.modeState.value.activeModeId)
        val now = Clock.System.now() + 1.seconds
        assertEquals(
            Res.string.index_button_mode_activated to "Marche rapide",
            command.switchMode(now, false, now),
        )
        assertEquals(walk, GestureRoutingPreferences(settings, PreferencesImpl(settings)).modeState.value.activeModeId)

        val local = FakeAgent(isCloud = false)
        for ((text, strings) in listOf("Repasse en mode par défaut." to french, "Switch to default mode" to english)) {
            val back = assertIs<ButtonModeAgent>(route(local, systemOne, text = text, strings = strings))
            val later = Clock.System.now() + 2.seconds
            back.switchMode(later, false, later)
            assertEquals(DEFAULT_BUTTON_MODE_ID, routing.modeState.value.activeModeId)
            routing.selectMode(walk)
        }
        assertEquals(0, systemOne.calls)
    }

    @Test
    fun localizedTemplatesAllowTheNameFirstAndLiteralPunctuation() = runTest {
        routing.createMode("散歩")
        val walk = routing.modeState.value.activeModeId
        routing.selectMode(DEFAULT_BUTTON_MODE_ID)
        val strings = english + (Res.string.index_button_mode_command to "%1\$s（モード）に切り替えて")
        val command = ButtonModeAgent.forCommand("散歩（モード）に切り替えて。", routing) { strings.getValue(it) }
        val now = Clock.System.now() + 1.seconds
        requireNotNull(command).switchMode(now, false, now)
        assertEquals(walk, routing.modeState.value.activeModeId)
        assertNull(ButtonModeAgent.forCommand("Passe en mode Marche", routing) { english.getValue(it) })
        assertNull(ButtonModeAgent.forCommand("Anything", routing) { "%1\$s" })
        assertNull(ButtonModeAgent.forCommand("Anything", routing) { "Anything" })
    }

    @Test
    fun ordinaryRequestsAndNegationsStayWithTheAgent() = runTest {
        val local = FakeAgent(isCloud = false)
        val classifier = FakeSystemOneAgent { "other" }
        val requests = listOf(
            "Ajoute des oignons", "Ne passe pas en mode Marche", "Note: passe en mode Marche",
            "Passe en mode", "Passe en mode Marche. Ajoute des oignons.",
            "Switch to dark mode", "Passe en mode Marche et ajoute des oignons",
        )
        for (text in requests) {
            for (strings in listOf(english, french)) {
                assertSame(local, route(local, classifier, text = text, strings = strings))
            }
        }
    }

    @Test
    fun missingAndAmbiguousNamesKeepTheCurrentMode() = runTest {
        routing.createMode("Walk")
        routing.createMode("WALK")
        routing.createMode("Office")
        val office = routing.modeState.value.activeModeId
        val now = Clock.System.now() + 1.seconds
        suspend fun response(name: String) = command("Switch to mode $name").switchMode(now, false, now).first
        assertEquals(Res.string.index_button_mode_unknown, response("Sport"))
        assertEquals(Res.string.index_button_mode_ambiguous, response("Walk"))
        assertEquals(Res.string.index_button_mode_active, response("Office"))
        assertEquals(office, routing.modeState.value.activeModeId)
    }

    private suspend fun command(text: String, preferences: GestureRoutingPreferences = routing) =
        requireNotNull(ButtonModeAgent.forCommand(text, preferences) { english.getValue(it) })

    @Test
    fun newestCaptureWinsEvenWhenBothCommandsWereQueued() = runTest {
        routing.createMode("Walk")
        val walk = routing.modeState.value.activeModeId
        routing.createMode("Office")
        val office = routing.modeState.value.activeModeId
        val now = Clock.System.now()
        routing.selectMode(DEFAULT_BUTTON_MODE_ID, now - 30.seconds)
        val first = command("Switch to Walk mode")
        val second = command("Switch to Office mode")
        first.switchMode(now - 20.seconds, false, now)
        assertEquals(walk, routing.modeState.value.activeModeId)
        second.switchMode(now - 10.seconds, false, now)
        assertEquals(office, routing.modeState.value.activeModeId)
        first.switchMode(now - 20.seconds, false, now)
        assertEquals(office, routing.modeState.value.activeModeId)
    }

    @Test
    fun retriesCannotUndoAManualSwitchEvenAfterRestart() = runTest {
        val before = Clock.System.now() - 1.seconds
        routing.createMode("Office")
        val office = routing.modeState.value.activeModeId
        val reloaded = GestureRoutingPreferences(settings, PreferencesImpl(settings))
        val back = command("Switch to default mode", reloaded)
        val now = Clock.System.now() + 1.seconds
        val skipped = Res.string.index_button_mode_skipped
        assertEquals(skipped, back.switchMode(before, false, now).first)
        assertEquals(skipped, back.switchMode(now, true, now).first)
        assertEquals(skipped, back.switchMode(null, false, now).first)
        assertEquals(skipped, back.switchMode(now, false, now + 10.minutes).first)
        assertEquals(office, reloaded.modeState.value.activeModeId)
    }

    @Test
    fun searchQuestionGoesToTheSearchAgent() = runTest {
        assertSame(search, route(cloud, FakeSystemOneAgent { "search_question" }))
    }

    @Test
    fun everyOtherIntentStaysOnTheDefaultAgent() = runTest {
        listOf("tool_question", "other").forEach {
            assertSame(cloud, route(cloud, FakeSystemOneAgent { it }))
        }
    }

    @Test
    fun noteSkipsTheAgentWhenTheCallerCanCaptureIt() = runTest {
        assertIs<CaptureOnlyAgent>(route(cloud, FakeSystemOneAgent { "note" }))
        assertSame(cloud, route(cloud, FakeSystemOneAgent { "note" }, canCapture = false))
    }

    @Test
    fun captureOnlyAgentOnlyRecordsTheInput() = runTest {
        val agent = CaptureOnlyAgent()

        agent.send(
            "Gate code is 1234",
            McpSession(emptyList(), this),
            SessionContext(timeBase = null, userMessageText = CompletableDeferred(null)),
        )

        assertEquals(
            listOf(ConversationMessageDocument(role = MessageRole.user, content = "Gate code is 1234")),
            agent.conversation.first(),
        )
    }

    @Test
    fun onDeviceAgentIsNotClassified() = runTest {
        val local = FakeAgent(isCloud = false)
        val systemOne = FakeSystemOneAgent { "search_question" }

        assertSame(local, route(local, systemOne))
        assertEquals(0, systemOne.calls)
    }

    @Test
    fun slowClassificationStaysOnTheDefaultAgent() = runTest {
        val stalled = FakeSystemOneAgent {
            delay(IntentAgentRouter.CLASSIFY_TIMEOUT + 1.seconds)
            "search_question"
        }

        assertSame(cloud, route(cloud, stalled))
    }

    @Test
    fun failedClassificationStaysOnTheDefaultAgent() = runTest {
        assertSame(cloud, route(cloud, FakeSystemOneAgent { throw SystemOneException("rejected") }))
        assertSame(cloud, route(cloud, FakeSystemOneAgent { throw IOException("offline") }))
    }
}
