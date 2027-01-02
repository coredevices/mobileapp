package coredevices.ring.agent

import com.russhwolf.settings.MapSettings
import coreapp.ring.generated.resources.Res
import coreapp.ring.generated.resources.index_button_mode_activated
import coreapp.ring.generated.resources.index_button_mode_active
import coreapp.ring.generated.resources.index_button_mode_ambiguous
import coreapp.ring.generated.resources.index_button_mode_skipped
import coreapp.ring.generated.resources.index_button_mode_unknown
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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

    private suspend fun TestScope.route(
        default: Agent,
        systemOne: SystemOneAgent,
        canCapture: Boolean = true,
        text: String = "Who won the game last night?",
    ): Agent = IntentAgentRouter(RecordingIntentClassifier(systemOne), routing, { emptyList() }) { search }
        .route(default, text, McpSession(emptyList(), this), canCapture)

    @Test
    fun modeCommandsBypassClassificationAndOnlySwitchAtExecution() = runTest {
        val systemOne = FakeSystemOneAgent { error("Unexpected classification") }
        routing.createMode("Marche rapide")
        val walk = routing.modeState.value.activeModeId
        routing.selectMode(DEFAULT_BUTTON_MODE_ID)
        val command = route(cloud, systemOne, text = "  PASSE en mode marche   rapide ! ")
        assertIs<ButtonModeAgent>(command)
        assertEquals(DEFAULT_BUTTON_MODE_ID, routing.modeState.value.activeModeId)
        val now = Clock.System.now() + 1.seconds
        assertEquals(
            Res.string.index_button_mode_activated to "Marche rapide",
            command.switchMode("Default", now, false, now),
        )
        assertEquals(walk, GestureRoutingPreferences(settings, PreferencesImpl(settings)).modeState.value.activeModeId)

        val local = FakeAgent(isCloud = false)
        for (text in listOf("Repasse en mode par défaut.", "Passe en mode Default", "Switch to default mode")) {
            val back = assertIs<ButtonModeAgent>(route(local, systemOne, text = text))
            val later = Clock.System.now() + 2.seconds
            back.switchMode("Default", later, false, later)
            assertEquals(DEFAULT_BUTTON_MODE_ID, routing.modeState.value.activeModeId)
            routing.selectMode(walk)
        }
        assertEquals(0, systemOne.calls)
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
            assertSame(local, route(local, classifier, text = text))
        }
    }

    @Test
    fun missingAndAmbiguousNamesKeepTheCurrentMode() {
        routing.createMode("Walk")
        routing.createMode("WALK")
        routing.createMode("Office")
        val office = routing.modeState.value.activeModeId
        val now = Clock.System.now() + 1.seconds
        fun response(name: String) = requireNotNull(ButtonModeAgent.forCommand("Switch to mode $name", routing))
            .switchMode("Default", now, false, now).first
        assertEquals(Res.string.index_button_mode_unknown, response("Sport"))
        assertEquals(Res.string.index_button_mode_ambiguous, response("Walk"))
        assertEquals(Res.string.index_button_mode_active, response("Office"))
        assertEquals(office, routing.modeState.value.activeModeId)
    }

    @Test
    fun newestCaptureWinsEvenWhenBothCommandsWereQueued() {
        routing.createMode("Walk")
        val walk = routing.modeState.value.activeModeId
        routing.createMode("Office")
        val office = routing.modeState.value.activeModeId
        val now = Clock.System.now()
        routing.selectMode(DEFAULT_BUTTON_MODE_ID, now - 30.seconds)
        val first = requireNotNull(ButtonModeAgent.forCommand("Switch to Walk mode", routing))
        val second = requireNotNull(ButtonModeAgent.forCommand("Switch to Office mode", routing))
        first.switchMode("Default", now - 20.seconds, false, now)
        assertEquals(walk, routing.modeState.value.activeModeId)
        second.switchMode("Default", now - 10.seconds, false, now)
        assertEquals(office, routing.modeState.value.activeModeId)
        first.switchMode("Default", now - 20.seconds, false, now)
        assertEquals(office, routing.modeState.value.activeModeId)
    }

    @Test
    fun retriesCannotUndoAManualSwitchEvenAfterRestart() {
        val before = Clock.System.now() - 1.seconds
        routing.createMode("Office")
        val office = routing.modeState.value.activeModeId
        val reloaded = GestureRoutingPreferences(settings, PreferencesImpl(settings))
        val back = requireNotNull(ButtonModeAgent.forCommand("Switch to default mode", reloaded))
        val now = Clock.System.now() + 1.seconds
        val skipped = Res.string.index_button_mode_skipped
        assertEquals(skipped, back.switchMode("Default", before, false, now).first)
        assertEquals(skipped, back.switchMode("Default", now, true, now).first)
        assertEquals(skipped, back.switchMode("Default", null, false, now).first)
        assertEquals(skipped, back.switchMode("Default", now, false, now + 10.minutes).first)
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
