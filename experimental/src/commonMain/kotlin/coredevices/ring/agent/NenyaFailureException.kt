package coredevices.ring.agent

import coredevices.ring.api.NenyaError
import coredevices.ring.api.NenyaResult

/** A nenya request that failed and would fail the same way if sent again. */
class NenyaFailureException(val error: NenyaError?, message: String) : Exception(message) {
    /** What to tell the user, for a failure that means something to them. */
    val userMessage: String? get() = when (error?.code) {
        NenyaError.MODEL_REFUSED,
        NenyaError.CONTENT_BLOCKED -> "The assistant declined this request"
        NenyaError.MISSING_TOKEN,
        NenyaError.INVALID_TOKEN,
        NenyaError.EMAIL_REQUIRED -> "Login required for cloud processing"
        else -> null
    }
}

/** The exception for a failed reply: an [AgentNetworkException] when retrying may help. */
internal fun NenyaResult<*>.toException(action: String): Exception =
    if (retryable) {
        AgentNetworkException("Transient failure when $action: ${describeFailure()}")
    } else {
        NenyaFailureException(error, "Failed when $action: ${describeFailure()}")
    }
