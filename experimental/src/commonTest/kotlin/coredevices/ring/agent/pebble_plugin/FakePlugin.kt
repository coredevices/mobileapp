package coredevices.ring.agent.pebble_plugin

import io.rebble.libpebblecommon.plugin.ActionDeclaration
import io.rebble.libpebblecommon.plugin.ActionResult
import io.rebble.libpebblecommon.plugin.IconPixelSize
import io.rebble.libpebblecommon.plugin.NativePlugin
import io.rebble.libpebblecommon.plugin.PluginManifest
import io.rebble.libpebblecommon.plugin.SourceDeclaration
import io.rebble.libpebblecommon.plugin.SourceEnvelope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.uuid.Uuid

// Supplied Bring! manifest excerpt with descriptions omitted. As in LockerPluginLoader,
// ignore fields outside the host model (displayName).
private val shoppingManifest = Json { ignoreUnknownKeys = true }.decodeFromString<PluginManifest>(
    """
    {
      "sources": [
        {
          "category":"shopping", "items":["list"],
          "properties":{
            "name":["shortText","longText"], "item_count":["numericValue","shortText","longText"],
            "items":["longText"]
          },
          "supportsMultiple":true, "callerPermissions":[], "suggestedRefreshIntervalSec":300
        },
        {
          "category":"shopping", "items":["item"],
          "properties":{
            "name":["shortText","longText"], "specification":["shortText","longText"], "list":["shortText"]
          },
          "supportsMultiple":true, "callerPermissions":[], "suggestedRefreshIntervalSec":300
        }
      ],
      "actions":[{
        "name":"add_items", "displayName":"Add to Bring!",
        "parameters":{
          "type":"object",
          "properties":{
            "items":{
              "type":"array", "minItems":1, "maxItems":50,
              "items":{
                "type":"object",
                "properties":{
                  "name":{"type":"string","minLength":1},
                  "specification":{"type":"string"}
                },
                "required":["name"], "additionalProperties":false
              }
            },
            "list":{"type":"string"}
          },
          "required":["items"], "additionalProperties":false
        },
        "targets":["shopping/list"], "destructive":false, "requiresConfirmation":false, "callerPermissions":[]
      }]
    }
    """
)

internal val shoppingAction = shoppingManifest.actions.single()

internal fun shoppingPlugin(
    result: ActionResult = ActionResult(ok = true),
    action: ActionDeclaration = shoppingAction,
) = FakePlugin(
    name = "Market",
    actions = listOf(action),
    sources = shoppingManifest.sources,
    result = result,
)

/**
 * A plugin that records every action invocation and answers with [result]. A declared source serves
 * its `category/item` entry in [envelopes], else [envelope].
 */
internal class FakePlugin(
    override val actions: List<ActionDeclaration> = emptyList(),
    override val name: String = "Music",
    override val description: String = "",
    override val pluginUuid: Uuid = Uuid.parse("00000000-0000-0000-0002-00000000000b"),
    private val result: ActionResult = ActionResult(ok = true, text = "done"),
    override val sources: List<SourceDeclaration> = emptyList(),
    private val envelope: SourceEnvelope? = null,
    private val envelopes: Map<String, SourceEnvelope> = emptyMap(),
) : NativePlugin {
    val invoked = mutableListOf<Pair<String, JsonObject>>()

    override fun observe(
        category: String,
        item: String,
        properties: List<String>?,
        iconPixelSize: IconPixelSize?,
        limit: Int?,
    ): Flow<SourceEnvelope> {
        if (!serves(category, item)) return emptyFlow()
        val served = envelopes["$category/$item"] ?: envelope ?: return emptyFlow()
        return flowOf(served)
    }

    override suspend fun invoke(action: String, args: JsonObject): ActionResult {
        invoked += action to args
        return result
    }
}
