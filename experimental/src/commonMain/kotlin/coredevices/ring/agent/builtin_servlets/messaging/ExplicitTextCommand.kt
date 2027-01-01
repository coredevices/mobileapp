package coredevices.ring.agent.builtin_servlets.messaging

internal data class ExplicitTextCommand(
    val contactName: String,
    val message: String,
    val scheduled: Boolean = false,
)

private const val TEXT_VERB = """(?:text|message|send\s+(?:a\s+)?(?:text(?:\s+message)?|message)\s+to)"""
private const val TIME_CUE = """(?:in\s+(?:[\p{L}\d.-]+\s+){1,5}(?:seconds?|minutes?|hours?|days?)\b|(?:today|tonight|tomorrow|later)\b|(?:at|on|after|when)\s+\S+)"""

private val messageStart = Regex("""^$TEXT_VERB\s+([\s\S]+)$""", RegexOption.IGNORE_CASE)
private val scheduledStart = Regex(
    """^schedule\s+(?:a\s+)?(?:text(?:\s+message)?|message)\s+to\s+([\s\S]+)$""",
    RegexOption.IGNORE_CASE,
)
private val timeBeforeMessage = Regex(
    """^$TIME_CUE[^\n]{0,60}?(?:,\s*|\s+)($TEXT_VERB\s+[\s\S]+)$""",
    RegexOption.IGNORE_CASE,
)
private val explicitRecipient = Regex(
    """^([^\n]+?)\s*(?:(?:(?<!\d):|:(?!\d))\s*|\s+(?:saying|that)(?:\s+|$))([\s\S]*)$""",
    RegexOption.IGNORE_CASE,
)
private val spokenWifeAlias = Regex(
    """^(?:my\s+)?wife(?=$|[\s,.!?])[\s,]*([\s\S]*)$""",
    RegexOption.IGNORE_CASE,
)
private val timeAfterRecipient = Regex(
    """^(.+?)\s+($TIME_CUE)(?:\s+[\s\S]*)?$""",
    RegexOption.IGNORE_CASE,
)
private val deliveryInstruction = Regex(
    """(?:^|[,;]\s+)send\s+(?:it|this|that)\s+$TIME_CUE""",
    RegexOption.IGNORE_CASE,
)

internal fun isPossibleTextCommand(input: String): Boolean = messageStart.matches(input.trim())

internal fun parseExplicitTextCommand(input: String, favorites: List<String> = emptyList()): ExplicitTextCommand? {
    val text = input.trim()
    val scheduledText = scheduledStart.matchEntire(text)?.groupValues?.get(1)
    val prefixedTime = timeBeforeMessage.matchEntire(text)?.groupValues?.get(1)
    val addressAndBody = scheduledText
        ?: messageStart.matchEntire(prefixedTime ?: text)?.groupValues?.get(1)
        ?: return null
    val explicit = explicitRecipient.matchEntire(addressAndBody)
    val spoken = spokenWifeAlias.matchEntire(addressAndBody)
    val (recipient, body) = if (explicit != null) {
        explicit.groupValues[1] to explicit.groupValues[2]
    } else if (spoken != null) {
        "wife" to spoken.groupValues[1]
    } else {
        val candidates = Regex("""\s+""").findAll(addressAndBody).takeWhile { it.range.first <= 120 }
            .map { addressAndBody.take(it.range.first).trimEnd(',') to addressAndBody.drop(it.range.last + 1) }
            .filter { (name, _) -> favorites.any { nameMatch(name, it) == NameMatch.Exact } }
            .toList()
        if (candidates.size == 1) {
            val (name, content) = candidates.single()
            val timed = Regex("""^$TIME_CUE""", RegexOption.IGNORE_CASE).containsMatchIn(content)
            return ExplicitTextCommand(name, content.trim(), scheduledText != null || prefixedTime != null ||
                timed || deliveryInstruction.containsMatchIn(content))
        }
        if (candidates.size > 1 || favorites.any { nameMatch(addressAndBody.trimEnd('.', '!', '?'), it) == NameMatch.Exact })
            return ExplicitTextCommand(addressAndBody, "")
        // An explicit "send a text to" request without a safe recipient/body
        // boundary still belongs to Messages, but must not send or create a note.
        if (scheduledText == null && prefixedTime == null && !text.startsWith("send ", ignoreCase = true)) return null
        addressAndBody to ""
    }
    val timedRecipient = timeAfterRecipient.matchEntire(recipient.trim())
    val contact = (timedRecipient?.groupValues?.get(1) ?: recipient).trim()
    val message = body.trim().takeUnless { it.all { char -> char in ".!?" } }.orEmpty()
    val spokenTime = explicit == null && spoken != null &&
        Regex("""^$TIME_CUE""", RegexOption.IGNORE_CASE).containsMatchIn(message)
    return ExplicitTextCommand(
        contactName = if (contact.equals("my wife", ignoreCase = true)) "wife" else contact,
        message = message,
        scheduled = scheduledText != null || prefixedTime != null || timedRecipient != null ||
            spokenTime || deliveryInstruction.containsMatchIn(message),
    )
}
