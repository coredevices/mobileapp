package coredevices.ring.service

import co.touchlab.kermit.Logger
import coredevices.ring.external.indexwebhook.IndexWebhookDeliveryQueue
import coredevices.ring.service.button.GestureDestination
import coredevices.ring.service.button.GestureRoutingPreferences
import coredevices.ring.service.button.RingGesture
import coredevices.ring.service.recordings.RecordingProcessingQueue
import io.rebble.libpebblecommon.connection.Plugins
import io.rebble.libpebblecommon.plugin.BuiltInPlugins
import io.rebble.libpebblecommon.plugin.PluginCaller
import io.rebble.libpebblecommon.plugin.SourceShapeNames
import io.rebble.libpebblecommon.plugin.SourceUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

class IndexButtonActionHandler(
    private val gestureRouting: GestureRoutingPreferences,
    sequenceRecorder: IndexButtonSequenceRecorder,
    private val webhookQueue: IndexWebhookDeliveryQueue,
    private val recordingQueue: RecordingProcessingQueue,
    private val plugins: Plugins,
) {
    companion object {
        private val logger = Logger.withTag("IndexButtonActionHandler")
    }
    private val sequenceEvents = sequenceRecorder.sequenceEvents()

    suspend fun handleButtonActions() {
        sequenceEvents.collect { handleSequence(it.presses, it.releasedAt) }
    }

    private suspend fun handleSequence(buttonPresses: List<ButtonPress>, releasedAt: Instant) {
        val action = gestureRouting.buttonActionFor(buttonPresses) ?: return
        try {
            when (action) {
                ButtonAction.PlayPause -> if (!plugins.controlMusic(action)) onPlayPause()
                ButtonAction.NextTrack -> if (!plugins.controlMusic(action)) onNextTrack()
                ButtonAction.PreviousTrack -> if (!plugins.controlMusic(action)) onPreviousTrack()
                is ButtonAction.Webhook -> webhookQueue.enqueueButtonEvent(action.gesture, releasedAt)
                is ButtonAction.AgentCommand -> recordingQueue.queueTextProcessing(
                    action.command,
                    buttonSequence = action.buttonSequence,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Failed to handle button action" }
            return
        }
        logger.i("Handled button action for sequence: ${buttonPresses.joinToString(", ") { it.name }}")
    }
}

sealed interface ButtonAction {
    data object PlayPause : ButtonAction
    data object NextTrack : ButtonAction
    data object PreviousTrack : ButtonAction
    data class Webhook(val gesture: RingGesture) : ButtonAction
    data class AgentCommand(val command: String, val buttonSequence: String) : ButtonAction
}

private const val MUSIC_CATEGORY = "music"
private const val MUSIC_TRACK = "track"
private const val MUSIC_PLAYING = "playing"
private const val MUSIC_SET_PLAYING = "set_playing"
private const val MUSIC_NEXT_TRACK = "next_track"
private const val MUSIC_PREVIOUS_TRACK = "previous_track"

/** Sends [action] to the session the watch's music controls target; false when there's none or it publishes no track. */
internal suspend fun Plugins.controlMusic(action: ButtonAction): Boolean {
    val plugin = getAllPlugins().firstOrNull { it.pluginUuid == BuiltInPlugins.MUSIC } ?: return false
    val update = read(PluginCaller.Host(), plugin, MUSIC_CATEGORY, MUSIC_TRACK, listOf(MUSIC_PLAYING))
    val track = (update as? SourceUpdate.Data)?.envelope?.instances?.firstOrNull() ?: return false
    val (name, args) = when (action) {
        ButtonAction.PlayPause -> {
            val shape = track.properties[MUSIC_PLAYING]?.get(SourceShapeNames.BOOLEAN) as? JsonObject
            val playing = (shape?.get("value") as? JsonPrimitive)?.booleanOrNull ?: return false
            MUSIC_SET_PLAYING to buildJsonObject { put("on", !playing) }
        }
        ButtonAction.NextTrack -> MUSIC_NEXT_TRACK to JsonObject(emptyMap())
        ButtonAction.PreviousTrack -> MUSIC_PREVIOUS_TRACK to JsonObject(emptyMap())
        else -> return false
    }
    return invoke(PluginCaller.Host(), plugin, name, args).ok
}

private val routingLogger = Logger.withTag("IndexButtonActionHandler")

/** What a click sequence should do under the current routes, or null when nothing. */
internal fun GestureRoutingPreferences.buttonActionFor(buttonPresses: List<ButtonPress>): ButtonAction? {
    val gesture = RingGesture.forSequence(buttonPresses)?.takeIf { it.isClick } ?: return null
    return when (destinationFor(gesture)) {
        GestureDestination.PlayPause -> ButtonAction.PlayPause
        GestureDestination.NextTrack -> ButtonAction.NextTrack
        GestureDestination.PreviousTrack -> ButtonAction.PreviousTrack
        GestureDestination.Webhook -> ButtonAction.Webhook(gesture)
        GestureDestination.AgentCommand -> {
            val command = commandFor(gesture).trim()
            if (command.isEmpty()) {
                routingLogger.w { "$gesture is routed to an agent command but none is set" }
                return null
            }
            ButtonAction.AgentCommand(
                command = command,
                buttonSequence = buttonPresses.toButtonSequenceString(),
            )
        }
        else -> null
    }
}
