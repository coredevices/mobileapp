@file:OptIn(ExperimentalSerializationApi::class)

package coredevices.indexai.data.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import co.touchlab.kermit.Logger
import coredevices.mcp.data.SemanticResult
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant

private val logger by lazy { Logger.withTag("ConversationMessage") }

@Serializable
data class ConversationMessageDocument(
    val role: MessageRole,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val content: String? = null,
    @SerialName("tool_calls")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val tool_calls: List<ToolCall>? = emptyList(),
    @SerialName("tool_call_id")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val tool_call_id: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @Serializable(with = TolerantSemanticResultSerializer::class)
    val semantic_result: SemanticResult? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val language_model_used: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @ColumnInfo(defaultValue = "0")
    val is_forced_tool: Boolean = false,
    /** Null means an ordinary message with no special handling. */
    @SerialName("message_tags")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @Serializable(with = TolerantMessageTagListSerializer::class)
    @ColumnInfo(name = "message_tags")
    val messageTags: List<MessageTag>? = null,
)

/** An assistant message tagged as the answer to the user's query. */
val ConversationMessageDocument.isAnswer: Boolean get() = answerTag != null

val ConversationMessageDocument.answerTag: MessageTag.AnswerResponse? get() =
    if (role == MessageRole.assistant) messageTags?.firstNotNullOfOrNull { it as? MessageTag.AnswerResponse } else null

@Serializable
sealed class MessageTag {
    /**
     * The assistant's final message answers the user's query rather than reporting an action.
     * @param itemId The answer feed item, when one was created (only search answers have one)
     * @param sources The web pages found for a search answer
     * @param cliffsnotes The answer in one line, when the message content opens with it and says more
     */
    @Serializable
    @SerialName("AnswerResponse")
    data class AnswerResponse(
        val itemId: String? = null,
        val sources: List<AnswerSource> = emptyList(),
        val cliffsnotes: String? = null,
    ) : MessageTag()
}

@Serializable
data class AnswerSource(
    val title: String,
    val siteName: String? = null,
    val url: String,
    val favicon: String? = null,
)

@Serializable
@Entity(
    foreignKeys = [
        ForeignKey(
            entity = LocalRecording::class,
            parentColumns = ["id"],
            childColumns = ["recordingId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("recordingId"),
        Index(value = ["recordingId", "role", "timestamp"]) // For querying latest tool result/first assistant message
    ]
)
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordingId: Long,
    @Serializable(with = TolerantInstantSerializer::class)
    val timestamp: Instant = Clock.System.now(),
    @Embedded
    val document: ConversationMessageDocument
)

@Serializable
data class MessageContentPart(
    val type: ContentPartType,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val text: String? = null,
    @SerialName("image_url")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val image_url: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val refusal: String? = null,
    @SerialName("input_audio")
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val input_audio: ContentInputAudio? = null,
)

@Suppress("EnumEntryName")
enum class ContentPartType {
    text,
    image,
    refusal,
    input_audio
}

@Serializable
data class ContentInputAudio(
    val data: String,
    val format: String
)

@Suppress("EnumEntryName")
enum class MessageRole {
    user,
    assistant,
    tool
}